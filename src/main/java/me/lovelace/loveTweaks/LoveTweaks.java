package me.lovelace.loveTweaks;

import me.lovelace.loveTweaks.enchantments.MagnetTask;
import me.lovelace.loveTweaks.commands.LoveTweaksAdminCommand;
import me.lovelace.loveTweaks.herald.HeraldManager;
import me.lovelace.loveTweaks.integration.ChatFilterIntegration;
import me.lovelace.loveTweaks.integration.NpcIntegration;
import me.lovelace.loveTweaks.placeholder.PlaytimeExpansion;
import me.lovelace.loveTweaks.items.CoordinateTeleportScroll;
import me.lovelace.loveTweaks.items.TeleportScroll;
import me.lovelace.loveTweaks.listeners.AutoRespawnListener;
import me.lovelace.loveTweaks.listeners.CoordinateTeleportScrollListener;
import me.lovelace.loveTweaks.listeners.EnchantmentListener;
import me.lovelace.loveTweaks.listeners.EnderChestListener;
import me.lovelace.loveTweaks.listeners.FirstJoinItemsListener;
import me.lovelace.loveTweaks.listeners.HeraldListener;
import me.lovelace.loveTweaks.listeners.HungerListener;
import me.lovelace.loveTweaks.listeners.ItemDropLossListener;
import me.lovelace.loveTweaks.listeners.MilkListener;
import me.lovelace.loveTweaks.listeners.BrewingListener;
import me.lovelace.loveTweaks.listeners.TeleportScrollListener;
import me.lovelace.loveTweaks.listeners.VanillaProtectionListener;
import me.lovelace.loveTweaks.managers.CoordinateTeleportScrollManager;
import me.lovelace.loveTweaks.managers.TeleportScrollManager;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import me.lovelace.loveTweaks.enchantments.CustomEnchantManager;
import me.lovelace.loveTweaks.enchantments.CustomEnchantListener;

import java.io.File;

public final class LoveTweaks extends JavaPlugin {

    private static LoveTweaks instance;

    private LoveTweaksConfig loveTweaksConfig;
    private NamespacedKey enderChestKey;
    private TeleportScrollManager teleportScrollManager;
    private CoordinateTeleportScrollManager coordTeleportScrollManager;
    private me.lovelace.loveTweaks.diagnostics.LungeTrace lungeTrace;
    public me.lovelace.loveTweaks.diagnostics.LungeTrace getLungeTrace(){return lungeTrace;}
    private CustomEnchantManager customEnchantManager;
    private me.lovelace.loveTweaks.items.DaggerRecipes daggerRecipes;

    private me.lovelace.loveTweaks.repair.Blacksmith blacksmith;
    private NpcIntegration npcIntegration;
    private ChatFilterIntegration chatFilterIntegration;
    private HeraldManager heraldManager;
    private BukkitTask heraldBroadcastTask;
    private BukkitTask magnetTask;
    private BukkitTask hungerTask;
    private EnderChestListener enderChestListener;
    private MilkListener milkListener;
    private BrewingListener brewingListener;
    private me.lovelace.loveTweaks.listeners.VanillaProtectionListener vanillaProtectionListener;
    private me.lovelace.loveTweaks.vanilla.AttributeSwapToggle attributeSwapToggle;
    private org.bukkit.scheduler.BukkitTask attributeSwapTask;

    private final me.lovelace.loveTweaks.listeners.VampirismListener vampirism = new me.lovelace.loveTweaks.listeners.VampirismListener();

    @Override
    public void onEnable() {
        // Apply the bundled style update before any module reads its documents.
        try {
            Class.forName("dev.lovelace.lovecore.gui.GuiStyles")
                    .getMethod("migrate", org.bukkit.plugin.java.JavaPlugin.class).invoke(null, this);
        } catch (java.lang.reflect.InvocationTargetException error) {
            throw new IllegalStateException("Обновление оформления остановлено; проверьте конфиги и резервные копии", error.getCause());
        } catch (ReflectiveOperationException error) {
            getLogger().warning("Оформление не обновлено: обновите LoveCore. Причина: " + error);
        }

        instance = this;

        loveTweaksConfig = new LoveTweaksConfig(this);
        getLogger().info("LoveTweaks config loaded.");

        if (!me.lovelace.loveTweaks.vanilla.AttributeSwapToggle.swapsWithoutToggle(getServer().getName())) {
            attributeSwapToggle = me.lovelace.loveTweaks.vanilla.AttributeSwapToggle.forPaper(getLogger());
        } else if (!loveTweaksConfig.isAttributeSwapEnabled()) {
            getLogger().warning("vanilla.attribute-swap.enabled: false на Soulshale не действует: ядро не умеет блокировать attribute swap.");
        }
        applyAttributeSwap();
        // Paper rebuilds its config on /paper reload, which resets the switch; keep re-applying it.
        attributeSwapTask = getServer().getScheduler().runTaskTimer(this, this::applyAttributeSwap, 600L, 600L);

        enderChestKey = new NamespacedKey(this, "ender_chest_inventory");

        warnAboutLegacyTeleportScrollFolder();

        TeleportScroll.init(this);
        teleportScrollManager = new TeleportScrollManager(this);
        getLogger().info("TeleportScroll manager initialized.");

        CoordinateTeleportScroll.init(this);
        coordTeleportScrollManager = new CoordinateTeleportScrollManager(this);
        getLogger().info("CoordinateTeleportScroll manager initialized.");

        me.lovelace.loveTweaks.items.PurificationPotion.init(this);
        getLogger().info("PurificationPotion initialized.");

        // Плейсхолдеры времени игры и статистики доступны другим плагинам через PlaceholderAPI.
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new PlaytimeExpansion(this).register();
            new me.lovelace.loveTweaks.placeholder.LoveTweaksExpansion(this).register();
            getLogger().info("Playtime and lovetweaks placeholders registered.");
        } else {
            getLogger().warning("PlaceholderAPI не найден — плейсхолдеры %playtime_*% работать не будут.");
        }

        // Королевский Глашатай
        npcIntegration = new NpcIntegration(this);
        try {
            blacksmith = new me.lovelace.loveTweaks.repair.Blacksmith(this, npcIntegration, () -> loveTweaksConfig.getHeraldNpcKey());
        } catch (Exception failure) {
            getLogger().log(java.util.logging.Level.SEVERE, "Кузнец отключён: не удалось загрузить заказы. Файл blacksmith.db сохранён.", failure);
        }
        getServer().getPluginManager().registerEvents(new me.lovelace.loveTweaks.repair.AnvilRepairListener(this), this);
        chatFilterIntegration = new ChatFilterIntegration();
        heraldManager = new HeraldManager(this, chatFilterIntegration);
        getLogger().info("Herald manager initialized.");

        lungeTrace=new me.lovelace.loveTweaks.diagnostics.LungeTrace(this);

        // Listeners
        enderChestListener = new EnderChestListener(this);
        getServer().getPluginManager().registerEvents(enderChestListener, this);
        EnchantmentListener enchantmentListener = new EnchantmentListener(this);
        getServer().getPluginManager().registerEvents(enchantmentListener, this);
        getServer().getPluginManager().registerEvents(new HungerListener(this), this);
        milkListener = new MilkListener(this);
        getServer().getPluginManager().registerEvents(milkListener, this);
        brewingListener = new BrewingListener(this);
        getServer().getPluginManager().registerEvents(brewingListener, this);
        getServer().getPluginManager().registerEvents(new me.lovelace.loveTweaks.listeners.LootFallbackListener(this, brewingListener, enchantmentListener), this);
        getServer().getPluginManager().registerEvents(new ItemDropLossListener(this), this);
        getServer().getPluginManager().registerEvents(new AutoRespawnListener(this), this);
        getServer().getPluginManager().registerEvents(new TeleportScrollListener(this, teleportScrollManager), this);
        getServer().getPluginManager().registerEvents(new CoordinateTeleportScrollListener(this, coordTeleportScrollManager), this);
        getServer().getPluginManager().registerEvents(new FirstJoinItemsListener(this), this);
        getServer().getPluginManager().registerEvents(new HeraldListener(this, heraldManager), this);
        registerHeraldNpcListener();
        vanillaProtectionListener = new VanillaProtectionListener(this);
        getServer().getPluginManager().registerEvents(vanillaProtectionListener, this);

        customEnchantManager = new CustomEnchantManager(this);
        getServer().getPluginManager().registerEvents(new CustomEnchantListener(this, customEnchantManager), this);
        getServer().getPluginManager().registerEvents(vampirism, this);
        getLogger().info("Custom enchantments initialized.");

        daggerRecipes = new me.lovelace.loveTweaks.items.DaggerRecipes(this, customEnchantManager);
        getServer().getPluginManager().registerEvents(daggerRecipes, this);
        daggerRecipes.start();
        magnetTask = getServer().getScheduler().runTaskTimer(this, new MagnetTask(this, customEnchantManager),
                MagnetTask.INTERVAL_TICKS, MagnetTask.INTERVAL_TICKS);

        // Единая административная команда: /lovetweaksadmin (алиас /lovetweaks — см. plugin.yml)
        LoveTweaksAdminCommand adminCommand = new LoveTweaksAdminCommand(this);
        getCommand("lovetweaksadmin").setExecutor(adminCommand);
        getCommand("lovetweaksadmin").setTabCompleter(adminCommand);

        // Back button of other plugins' craftsman menus (the anchor master): works only inside their short call window.
        getCommand("craftsmanhub").setExecutor((sender, command, label, args) -> {
            if (sender instanceof org.bukkit.entity.Player player && blacksmith != null
                    && player.getMetadata("craftsman_back_until").stream().anyMatch(v -> v.asLong() > System.currentTimeMillis())) {
                blacksmith.openHub(player);
            }
            return true;
        });

        getCommand("scrollcancel").setExecutor(
                new me.lovelace.loveTweaks.commands.ScrollCancelCommand(teleportScrollManager, coordTeleportScrollManager));

        // Hunger exhaustion task
        startHungerTask();

        // Herald broadcast task
        startHeraldBroadcastTask();
    }

    /** Called by LoveEssential's /craftguide by reflection: the icon to show for an ingredient, null to keep the material. */
    public org.bukkit.inventory.ItemStack craftGuideIngredient(String recipeKey, org.bukkit.Material shown) {
        return daggerRecipes == null ? null : daggerRecipes.guideIngredient(recipeKey, shown);
    }

    /**
     * Registers the Herald NPC click/damage handlers. They use LoveCore's NPC events, so a missing or
     * incompatible LoveCore API disables only the NPC binding, never the plugin.
     */
    private void registerHeraldNpcListener() {
        try {
            getServer().getPluginManager().registerEvents(
                    new me.lovelace.loveTweaks.listeners.HeraldNpcListener(this, heraldManager, npcIntegration), this);
        } catch (LinkageError error) {
            getLogger().warning("LoveCore NPC API недоступен — клик по NPC Глашатая отключён: " + error);
            return;
        }
        // Providers register late, so the check runs once the server has finished starting.
        getServer().getScheduler().runTaskLater(this, () -> {
            if (loveTweaksConfig.isHeraldEnabled() && !loveTweaksConfig.getHeraldNpcKey().isEmpty()) {
                npcIntegration.checkBinding(loveTweaksConfig.getHeraldNpcKey());
                npcIntegration.provider();
            }
        }, 200L);
    }

    private void warnAboutLegacyTeleportScrollFolder() {
        File pluginsFolder = getDataFolder().getParentFile();
        if (pluginsFolder == null) {
            return;
        }
        File legacyFolder = new File(pluginsFolder, "LoveTeleportScroll");
        if (legacyFolder.isDirectory()) {
            getLogger().warning("Найдена папка " + legacyFolder.getPath() + " — она не используется LoveTweaks. "
                    + "Весь конфиг свитков телепортации хранится в " + getDataFolder().getPath()
                    + "/config.yml (секции teleport-scroll / coord-teleport-scroll). "
                    + "Эту папку можно безопасно удалить после сверки её содержимого.");
        }
    }

    private void startHungerTask() {
        if (hungerTask != null) {
            hungerTask.cancel();
            hungerTask = null;
        }
        if (loveTweaksConfig.getExtraExhaustionPerSecond() > 0) {
            hungerTask = new BukkitRunnable() {
                @Override
                public void run() {
                    for (Player player : getServer().getOnlinePlayers()) {
                        if (!loveTweaksConfig.isHungerEventActive()) {
                            return;
                        }
                        if (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE) {
                            player.setExhaustion((float) (player.getExhaustion() + loveTweaksConfig.getExtraExhaustionPerSecond()));
                        }
                    }
                }
            }.runTaskTimer(this, 20L, 20L);
        }
    }

    private void startHeraldBroadcastTask() {
        if (heraldBroadcastTask != null) heraldBroadcastTask.cancel();
        long intervalTicks = 20L * 60L;
        heraldBroadcastTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (loveTweaksConfig.isHeraldEnabled()) {
                    heraldManager.tickBroadcast();
                }
            }
        }.runTaskTimer(this, intervalTicks, intervalTicks);
    }

    @Override
    public void onDisable() {
        if (blacksmith != null) try { blacksmith.close(); }
        catch (Exception failure) { getLogger().log(java.util.logging.Level.SEVERE, "Не удалось закрыть хранилище кузнеца", failure); }
        if(lungeTrace!=null)lungeTrace.close();
        if (attributeSwapTask != null) {
            attributeSwapTask.cancel();
            attributeSwapTask = null;
        }
        if (attributeSwapToggle != null) attributeSwapToggle.restore();
        if (magnetTask != null) {
            magnetTask.cancel();
            magnetTask = null;
        }
        if (hungerTask != null) {
            hungerTask.cancel();
            hungerTask = null;
        }
        if (heraldBroadcastTask != null) {
            heraldBroadcastTask.cancel();
            heraldBroadcastTask = null;
        }
        if (teleportScrollManager != null) teleportScrollManager.cancelAll();
        if (coordTeleportScrollManager != null) coordTeleportScrollManager.cancelAll();
        if (milkListener != null) milkListener.clearAll();
        if (enderChestListener != null) enderChestListener.closeAll();
        getLogger().info("LoveTweaks disabled.");
    }

    /**
     * Полная перезагрузка плагина: конфиг, число слотов Глашатая и повторяющиеся таски. Используется командой
     * {@code /lovetweaksadmin reload} — см. {@link me.lovelace.loveTweaks.commands.LoveTweaksAdminCommand}.
     */
    public void reloadAll() {
        loveTweaksConfig.loadConfig();
        npcIntegration.resetWarnings();
        me.lovelace.loveTweaks.utils.ItemsAdderHook.resetCache();
        if (teleportScrollManager != null) teleportScrollManager.cancelAll();
        if (coordTeleportScrollManager != null) coordTeleportScrollManager.cancelAll();
        if (milkListener != null) milkListener.reload();
        if (brewingListener != null) brewingListener.removeBrewingStandRecipes();
        if (enderChestListener != null) enderChestListener.closeAll();
        heraldManager.resize(loveTweaksConfig.getHeraldSlots());
        if (vanillaProtectionListener != null) vanillaProtectionListener.applyGameRules();
        applyAttributeSwap();
        startHungerTask();
        startHeraldBroadcastTask();
    }

    private void applyAttributeSwap() {
        if (attributeSwapToggle == null) return;
        if (loveTweaksConfig.isAttributeSwapEnabled()) attributeSwapToggle.apply(true);
        else attributeSwapToggle.restore();
    }

    public static LoveTweaks getInstance() { return instance; }
    public LoveTweaksConfig getLoveTweaksConfig() { return loveTweaksConfig; }
    public NamespacedKey getEnderChestKey() { return enderChestKey; }
    public TeleportScrollManager getTeleportScrollManager() { return teleportScrollManager; }
    public CoordinateTeleportScrollManager getCoordTeleportScrollManager() { return coordTeleportScrollManager; }
    public me.lovelace.loveTweaks.repair.Blacksmith getBlacksmith() { return blacksmith; }
    public NpcIntegration getNpcIntegration() { return npcIntegration; }
    public HeraldManager getHeraldManager() { return heraldManager; }
    public EnderChestListener getEnderChestListener() { return enderChestListener; }
    public MilkListener getMilkListener() { return milkListener; }
    public BrewingListener getBrewingListener() { return brewingListener; }
    public me.lovelace.loveTweaks.listeners.VampirismListener getVampirism() { return vampirism; }
    public CustomEnchantManager getCustomEnchantManager() { return customEnchantManager; }
}
