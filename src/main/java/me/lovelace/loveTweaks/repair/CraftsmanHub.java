package me.lovelace.loveTweaks.repair;

import me.lovelace.loveTweaks.utils.GuiItemUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The craftsman's counter: one NPC for repairs, the anchor master (LoveClaims) and the clan banner (LoveClans).
 * A root menu (gui_gen: 27 slots, slot 0 the NPC, the sections centred in the work row, Close at the end of the
 * footer). The other plugins are reached through their own commands, which accept the call for a few seconds after
 * this hub sets the {@code craftsman_hub_until} metadata (no shared classes, no jitpack coupling).
 */
final class CraftsmanHub implements Listener {

    static final String HUB_KEY = "craftsman_hub_until";
    private static final int CLOSE = 26;

    private final JavaPlugin plugin;
    private final Blacksmith smith;
    private final GuiText gui;

    /** One entry of the work row. */
    private record Section(String material, String nameKey, String loreKey, Consumer<Player> action) {
    }

    // Defaults for the brewing section: a config.yml saved before 2026-12-12 has no such keys (and no Bukkit default fills a missing nested block).
    private static final String BREW_NAME = "&6Бочки и аппараты &8| &eПивоварение";
    private static final List<String> BREW_LORE = List.of("&8Пивоварение", "", "&7Купить бочку для выдержки", "&7или варочный аппарат",
            "&8&m─────────────────────", "&aЛКМ &8— &7открыть");

    /**
     * Why the banner desk of LoveClans would refuse the player (code of {@code LoveClansAPI#bannerDeskBlock}), or null.
     * Reflection, no shared classes; any failure means "do not block": the desk itself still has the last word.
     */
    private String bannerBlock(Player player) {
        try {
            var clans = Bukkit.getPluginManager().getPlugin(plugin.getConfig().getString("blacksmith.hub.banner.plugin", "LoveClans"));
            if (clans == null || !clans.isEnabled()) return null;
            Class<?> api = Class.forName("me.lovelace.loveclans.api.LoveClansAPI", true, clans.getClass().getClassLoader());
            Object instance = api.getMethod("getInstance").invoke(null);
            return (String) api.getMethod("bannerDeskBlock", Player.class).invoke(instance, player);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** gui_gen 10.4: grey name "Name | Недоступно", then the divider, the status, the reason and the blocked click. */
    private String blockedName(Player p, Section s) {
        String plain = nameOf(p, s).replaceAll("(?i)&[0-9a-fk-or]", "");
        int bar = plain.indexOf('|');
        return "&7" + (bar < 0 ? plain : plain.substring(0, bar)).strip() + " &8| &cНедоступно";
    }

    private List<String> blockedLore(Section s, String block) {
        List<String> out = new ArrayList<>();
        for (String line : loreOf(s)) {
            if (line.contains("─") || line.contains("ЛКМ")) continue; // the working lore minus its click line
            out.add(line);
        }
        out.add("&8&m─────────────────────");
        out.add("&c✕ Действие недоступно");
        out.add("&cПричина: &7" + BANNER_REASONS.getOrDefault(block, BANNER_REASONS.get("unavailable")));
        out.add("&8ЛКМ — открыть (заблокировано)");
        return out;
    }

    private static final java.util.Map<String, String> BANNER_REASONS = java.util.Map.of(
            "already-in-clan", "Вы уже состоите в клане",
            "has-banner", "Знамя клана уже у вас",
            "no-economy", "Экономика недоступна",
            "no-funds", "Не хватает монет",
            "unavailable", "Раздел недоступен");

    private String nameOf(Player p, Section s) {
        String v = gui.text(s.nameKey());
        return v.equals(s.nameKey()) && s.nameKey().equals("hub-brewing") ? BREW_NAME : v;
    }

    private List<String> loreOf(Section s) {
        List<String> v = gui.lore(s.loreKey());
        return v.isEmpty() && s.loreKey().equals("hub-brewing-lore") ? BREW_LORE : v;
    }

    static final class Menu implements InventoryHolder {
        private Inventory inventory;
        private final List<Section> sections;
        private final int[] slots;
        private final java.util.Set<Integer> blocked = new java.util.HashSet<>();

        Menu(List<Section> sections, int[] slots) {
            this.sections = sections;
            this.slots = slots;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    CraftsmanHub(JavaPlugin plugin, Blacksmith smith) {
        this.plugin = plugin;
        this.smith = smith;
        this.gui = new GuiText(plugin);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("blacksmith.hub.enabled", true);
    }

    private boolean pluginOn(String key) {
        String name = plugin.getConfig().getString("blacksmith.hub." + key + ".plugin", "");
        String command = plugin.getConfig().getString("blacksmith.hub." + key + ".command", "");
        if (key.equals("brewing")) { // see BREW_NAME: old configs lack the block, the defaults live in code
            if (name.isBlank()) name = "LoveBrewing";
            if (command.isBlank()) command = "brewequipment";
        }
        return !name.isBlank() && Bukkit.getPluginManager().isPluginEnabled(name) && !command.isBlank();
    }

    /** Sections in order; repair always, the others only when their plugin is on the server. */
    List<Section> sections() {
        List<Section> out = new ArrayList<>();
        out.add(new Section(GuiHeads.SETTINGS, "hub-repair", "hub-repair-lore", p -> smith.open(p, true)));
        if (pluginOn("anchors")) out.add(new Section(GuiHeads.MOVE_ANCHOR, "hub-anchors", "hub-anchors-lore", p -> run(p, "anchors")));
        if (pluginOn("brewing")) out.add(new Section(GuiHeads.SETTINGS, "hub-brewing", "hub-brewing-lore", p -> run(p, "brewing")));
        if (pluginOn("banner")) out.add(new Section(GuiHeads.MEMBERS, "hub-banner", "hub-banner-lore", p -> run(p, "banner")));
        return out;
    }

    /** True when the NPC should show the hub: it is on and there is something besides repair to choose. */
    boolean shouldOpen() {
        return enabled() && sections().size() > 1;
    }

    /** Slots of {@code count} buttons centred in the work row of a 27-slot menu (gui_gen RULE 6). */
    static int[] centered(int count) {
        return switch (count) {
            case 1 -> new int[]{13};
            case 2 -> new int[]{12, 14};
            case 3 -> new int[]{11, 13, 15};
            case 4 -> new int[]{10, 12, 14, 16};
            case 5 -> new int[]{11, 12, 13, 14, 15};
            case 6 -> new int[]{10, 11, 12, 14, 15, 16};
            default -> new int[]{10, 11, 12, 13, 14, 15, 16};
        };
    }

    void open(Player player) {
        List<Section> sections = sections();
        int[] slots = centered(Math.min(sections.size(), 7));
        Menu menu = new Menu(sections, slots);
        player.closeInventory();
        menu.inventory = Bukkit.createInventory(menu, 27, GuiItemUtil.colorize(player, gui.text("hub-title")));
        ItemStack glass = GuiItemUtil.buildItem(player, "GRAY_STAINED_GLASS_PANE", " ", List.of());
        for (int i = 0; i < 9; i++) menu.inventory.setItem(i, glass);
        for (int i = 18; i < 27; i++) menu.inventory.setItem(i, glass);
        menu.inventory.setItem(0, GuiItemUtil.buildItem(player, GuiHeads.NPC, gui.text("hub-npc"), gui.lore("hub-npc-lore")));
        for (int i = 0; i < slots.length && i < sections.size(); i++) {
            Section s = sections.get(i);
            String block = s.nameKey().equals("hub-banner") ? bannerBlock(player) : null;
            if (block != null) {
                menu.blocked.add(slots[i]);
                menu.inventory.setItem(slots[i], GuiItemUtil.buildItem(player, "GRAY_DYE", blockedName(player, s), blockedLore(s, block)));
                continue;
            }
            menu.inventory.setItem(slots[i], GuiItemUtil.buildItem(player, s.material(), nameOf(player, s), loreOf(s)));
        }
        menu.inventory.setItem(CLOSE, GuiItemUtil.buildItem(player, GuiHeads.BARRIER, gui.text("close"), List.of()));
        player.openInventory(menu.inventory);
    }

    private String text(String key) {
        return plugin.getConfig().getString("blacksmith.text." + key, key);
    }

    /**
     * Runs the other plugin's command for the player, with the hub's short permission window set.
     * Runs one tick AFTER the click: closing this menu and opening the next one inside the same click event is refused on
     * cores such as Soulshale, and the window must not be removed right after the call because such a core may queue the
     * command (the timestamp itself already ends the window).
     */
    private void run(Player player, String key) {
        String command = plugin.getConfig().getString("blacksmith.hub." + key + ".command", "");
        if (command.isBlank() && key.equals("brewing")) command = "brewequipment";
        if (command.isBlank()) return;
        // 2026-12-25: LoveClaims renamed /ac to /claim; older config.yml files still name the old one.
        String finalCommand = command.replaceFirst("^ac(?= |$)", "claim");
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            player.setMetadata(HUB_KEY, new FixedMetadataValue(plugin, System.currentTimeMillis() + 5_000L));
            player.closeInventory();
            boolean ran = player.performCommand(finalCommand);
            if (!ran) {
                plugin.getLogger().warning("Craftsman hub: command '/" + finalCommand + "' for section '" + key + "' was not run");
                player.sendMessage(GuiItemUtil.colorize(player, "&cРаздел сейчас недоступен."));
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                // Only an expired window is removed: a newer click may have set a fresh one meanwhile.
                if (player.getMetadata(HUB_KEY).stream().noneMatch(v -> v.asLong() > System.currentTimeMillis()))
                    player.removeMetadata(HUB_KEY, plugin);
            }, 120L);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getRawSlot();
        if (slot == CLOSE) {
            player.closeInventory();
            return;
        }
        for (int i = 0; i < menu.slots.length && i < menu.sections.size(); i++) {
            if (menu.slots[i] == slot && event.getClick() == org.bukkit.event.inventory.ClickType.LEFT) {
                if (menu.blocked.contains(slot)) {
                    // gui_gen 10.4: a refused click makes the bass sound and says why in one short line
                    player.playSound(player.getLocation(), org.bukkit.Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 1f);
                    String code = bannerBlock(player);
                    if (code != null) player.sendMessage(GuiItemUtil.colorize(player,
                            "&cЗнамя недоступно: &7" + BANNER_REASONS.getOrDefault(code, BANNER_REASONS.get("unavailable"))));
                    return;
                }
                var action = menu.sections.get(i).action();
                // One tick later: the repair menu and the other plugins' menus must not open inside this click event.
                Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) action.accept(player); });
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) event.setCancelled(true);
    }
}
