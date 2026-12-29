package me.lovelace.loveTweaks.listeners;

import com.destroystokyo.paper.event.player.PlayerAdvancementCriterionGrantEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import me.lovelace.loveTweaks.LoveTweaks;
import me.lovelace.loveTweaks.utils.GuiItemUtil;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import me.lovelace.loveTweaks.utils.AdvancementPack;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;

/**
 * Обработчик отключения ванильных ограничений:
 * 1. Ванильные достижения (Advancements) — полное отключение критериев, аннулирование прогресса и скрытие анонсов.
 * 2. Ванильные жалобы (Chat Reporting) — лишение сообщений криптографических подписей.
 * 3. Ванильные команды жалоб, друзей и достижений.
 */
public class VanillaProtectionListener implements Listener {

    /** Per-player marker: the advancement wipe already ran once (bump the suffix to force a re-run). */
    private static final NamespacedKey ADV_RESET_KEY = new NamespacedKey("lovetweaks", "adv_reset_v1");

    private final LoveTweaks plugin;

    public VanillaProtectionListener(LoveTweaks plugin) {
        this.plugin = plugin;
        applyGameRules();
    }

    /**
     * Применяет настройки игровых правил ко всем загруженным мирам.
     */
    public void applyGameRules() {
        syncAdvancementPack();
        if (!plugin.getLoveTweaksConfig().isDisableAdvancements()) {
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            setAdvancementGameRule(world);
        }
    }

    /**
     * With advancements off the server should not load them at all: the cancelling handler below only
     * covers the run before the pack is read and advancements other packs add.
     */
    private void syncAdvancementPack() {
        List<World> worlds = Bukkit.getWorlds();
        if (worlds.isEmpty()) {
            return;
        }
        try {
            Path level = AdvancementPack.levelFolder(worlds.get(0).getWorldFolder().toPath());
            if (level == null) {
                plugin.getLogger().warning("Папка мира с level.dat не найдена: датапак отключения достижений не записан.");
                return;
            }
            AdvancementPack.Change change =
                    AdvancementPack.sync(level, plugin.getLoveTweaksConfig().isDisableAdvancements());
            if (change == AdvancementPack.Change.FOREIGN) {
                plugin.getLogger().warning("В " + AdvancementPack.FOLDER + " лежит чужой датапак: не трогаю его.");
            } else if (change != AdvancementPack.Change.NONE) {
                plugin.getLogger().info("Датапак отключения достижений "
                        + (change == AdvancementPack.Change.ADDED ? "записан" : "удалён")
                        + ": вступит в силу после перезапуска сервера.");
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось обновить датапак отключения достижений: " + e);
        }
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        if (plugin.getLoveTweaksConfig().isDisableAdvancements()) {
            setAdvancementGameRule(event.getWorld());
        }
    }

    @SuppressWarnings("deprecation")
    private void setAdvancementGameRule(World world) {
        try {
            world.setGameRule(GameRule.ANNOUNCE_ADVANCEMENTS, false);
        } catch (Throwable ignored) {}
    }

    /**
     * Блокирует получение любых критериев достижений.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAdvancementGrant(PlayerAdvancementCriterionGrantEvent event) {
        if (plugin.getLoveTweaksConfig().isDisableAdvancements()) {
            event.setCancelled(true);
        }
    }

    /**
     * Предотвращает оповещения о выполнении достижений.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAdvancementDone(PlayerAdvancementDoneEvent event) {
        if (plugin.getLoveTweaksConfig().isDisableAdvancements()) {
            event.message(null);
        }
    }

    /**
     * Сбрасывает сохраненные достижения при входе игрока — не более одного раза на игрока.
     * Пока достижения выключены, ничего нового не выдаётся, поэтому повторный полный проход
     * по всем достижениям на главном потоке при каждом входе ничего не меняет. Метка хранится в PDC игрока.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!plugin.getLoveTweaksConfig().isDisableAdvancements()) {
            return;
        }

        Player player = event.getPlayer();
        if (isAdvancementResetDone(player)) {
            return;
        }

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            Iterator<Advancement> it = Bukkit.advancementIterator();
            while (it.hasNext()) {
                Advancement adv = it.next();
                AdvancementProgress progress = player.getAdvancementProgress(adv);
                if (!progress.getAwardedCriteria().isEmpty()) {
                    for (String criterion : progress.getAwardedCriteria()) {
                        progress.revokeCriteria(criterion);
                    }
                }
            }
            markAdvancementResetDone(player);
        });
    }

    /**
     * Marker read. Any failure counts as "not done": the scan is idempotent, so a repeat is only a cost,
     * while a false "done" would leave stale advancements for good.
     */
    private boolean isAdvancementResetDone(Player player) {
        try {
            PersistentDataContainer pdc = player.getPersistentDataContainer();
            Byte value = pdc.get(ADV_RESET_KEY, PersistentDataType.BYTE);
            return value != null && value == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Marker write, only after the scan finished; a failure just means one more scan on the next join. */
    private void markAdvancementResetDone(Player player) {
        try {
            player.getPersistentDataContainer().set(ADV_RESET_KEY, PersistentDataType.BYTE, (byte) 1);
        } catch (Throwable t) {
            plugin.getLogger().warning("Не удалось записать метку сброса достижений для " + player.getName() + ": " + t);
        }
    }

    /**
     * Предотвращает возможность жалоб на сообщения (No Chat Reports).
     * Отменяет подписанное событие и рассылает его как неподписанное системное сообщение всем получателям.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerChat(AsyncChatEvent event) {
        if (!plugin.getLoveTweaksConfig().isDisableChatReports()) {
            return;
        }

        event.setCancelled(true);
        Player player = event.getPlayer();
        Component rendered = event.renderer().render(player, player.displayName(), event.message(), player);

        for (Audience viewer : event.viewers()) {
            viewer.sendMessage(rendered);
        }
    }

    /**
     * Блокирует ванильные команды жалоб, достижений и друзей.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.getLoveTweaksConfig().isDisableFriendsAndReports()) {
            return;
        }

        String msg = event.getMessage().trim();
        if (msg.isEmpty()) {
            return;
        }
        if (msg.startsWith("/")) {
            msg = msg.substring(1).trim();
        }
        if (msg.isEmpty()) {
            return;
        }

        String[] parts = msg.split("\\s+", 2);
        String cmd = parts[0].toLowerCase();
        if (cmd.contains(":")) {
            cmd = cmd.substring(cmd.indexOf(':') + 1);
        }

        for (String blocked : plugin.getLoveTweaksConfig().getBlockedVanillaCommands()) {
            if (cmd.equalsIgnoreCase(blocked)) {
                event.setCancelled(true);
                event.getPlayer().sendMessage(GuiItemUtil.colorize(plugin.getLoveTweaksConfig().getDisabledVanillaCommandMessage()));
                return;
            }
        }
    }
}
