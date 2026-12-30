package me.lovelace.loveTweaks.items;

import me.lovelace.loveTweaks.enchantments.CustomEnchantManager;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Crafter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Workbench crafts of the three ExecutableItems daggers (owner, 2026-12-29). The dagger itself always comes from
 * ExecutableItems, so it keeps the texture, attributes and recognition configured there.
 *
 * <p>The netherite upgrade takes a netherite ingot and the diamond dagger. The dagger's material is a plain diamond
 * sword to the recipe system (Soulshale has no ExactChoice), so every craft path checks that the sword really is it.
 */
public final class DaggerRecipes implements Listener {

    static final String IRON_ID = "voidcore_iron_dagger";
    static final String DIAMOND_ID = "voidcore_diamond_dagger";
    static final String NETHERITE_ID = "voidcore_netherite_dagger";
    static final String IRON_KEY = "dagger_iron";
    static final String DIAMOND_KEY = "dagger_diamond";
    static final String NETHERITE_KEY = "dagger_netherite";

    private final Plugin plugin;
    /** Copies custom enchantments from the old dagger to the upgraded one. */
    private final BiConsumer<ItemStack, ItemStack> customEnchants;
    /** ExecutableItems id and viewer -> a fresh item, null when the id is unknown. */
    private final BiFunction<String, Player, ItemStack> factory;
    /** The ExecutableItems id of an item, null for anything else. */
    private final Function<ItemStack, String> identify;
    private BukkitTask retry;

    public DaggerRecipes(@NotNull Plugin plugin, @NotNull CustomEnchantManager enchants) {
        this(plugin, new ExecutableItemsBridge(plugin), (from, to) ->
                enchants.getEnchantments(from).forEach((type, level) -> enchants.applyEnchantment(to, type, level)));
    }

    private DaggerRecipes(Plugin plugin, ExecutableItemsBridge bridge, BiConsumer<ItemStack, ItemStack> customEnchants) {
        this(plugin, bridge::build, bridge::id, customEnchants);
    }

    DaggerRecipes(@NotNull Plugin plugin, @NotNull BiFunction<String, Player, ItemStack> factory,
                  @NotNull Function<ItemStack, String> identify, @NotNull BiConsumer<ItemStack, ItemStack> customEnchants) {
        this.plugin = plugin;
        this.factory = factory;
        this.identify = identify;
        this.customEnchants = customEnchants;
    }

    /** ExecutableItems loads its items after the server has started, so keep trying for up to 15 minutes. */
    public void start() {
        if (register() || Bukkit.getPluginManager().getPlugin("ExecutableItems") == null) return;
        int[] tries = {0};
        retry = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            boolean done = register();
            if (!done && ++tries[0] < 180) return;
            if (!done) plugin.getLogger().warning("Крафты кинжалов не зарегистрированы: ExecutableItems не отдаёт предметы "
                    + IRON_ID + ", " + DIAMOND_ID + ", " + NETHERITE_ID + ".");
            retry.cancel();
        }, 100L, 100L);
    }

    /** @return true when all three recipes are registered. */
    boolean register() {
        boolean iron = shaped(IRON_KEY, IRON_ID, Material.IRON_INGOT);
        boolean diamond = shaped(DIAMOND_KEY, DIAMOND_ID, Material.DIAMOND);
        boolean netherite = upgrade();
        return iron && diamond && netherite;
    }

    private boolean shaped(String key, String id, Material blade) {
        ItemStack result = factory.apply(id, null);
        if (result == null) return false;
        ShapedRecipe recipe = new ShapedRecipe(new NamespacedKey(plugin, key), result);
        recipe.shape(" M", "S ");
        recipe.setIngredient('M', blade);
        recipe.setIngredient('S', Material.STICK);
        add(recipe.getKey(), recipe);
        return true;
    }

    private boolean upgrade() {
        ItemStack result = factory.apply(NETHERITE_ID, null);
        ItemStack diamond = factory.apply(DIAMOND_ID, null);
        if (result == null || diamond == null) return false;
        ShapelessRecipe recipe = new ShapelessRecipe(new NamespacedKey(plugin, NETHERITE_KEY), result);
        recipe.addIngredient(new RecipeChoice.MaterialChoice(diamond.getType()));
        recipe.addIngredient(Material.NETHERITE_INGOT);
        add(recipe.getKey(), recipe);
        return true;
    }

    private void add(NamespacedKey key, Recipe recipe) {
        Bukkit.removeRecipe(key);
        Bukkit.addRecipe(recipe);
    }

    /** Craft guide hook (LoveEssential): show the real diamond dagger instead of a plain diamond sword. */
    public @Nullable ItemStack guideIngredient(@NotNull String recipeKey, @NotNull Material shown) {
        if (!recipeKey.equals(NETHERITE_KEY) || shown == Material.NETHERITE_INGOT) return null;
        return factory.apply(DIAMOND_ID, null);
    }

    @EventHandler
    public void onPrepare(PrepareItemCraftEvent event) {
        String key = keyOf(event.getRecipe());
        if (key == null) return;
        Player viewer = event.getView().getPlayer() instanceof Player player ? player : null;
        event.getInventory().setResult(result(key, event.getInventory().getMatrix(), viewer));
    }

    /** The Crafter block never fires PrepareItemCraftEvent. */
    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        String key = keyOf(event.getRecipe());
        if (key == null) return;
        ItemStack[] matrix = event.getBlock().getState() instanceof Crafter crafter
                ? crafter.getInventory().getContents() : new ItemStack[0];
        ItemStack result = result(key, matrix, null);
        if (result == null) event.setCancelled(true);
        else event.setResult(result);
    }

    /** What the grid really gives, or null when a plain diamond sword stands in for the diamond dagger. */
    private @Nullable ItemStack result(String key, ItemStack[] matrix, @Nullable Player viewer) {
        return switch (key) {
            case IRON_KEY -> factory.apply(IRON_ID, viewer);
            case DIAMOND_KEY -> factory.apply(DIAMOND_ID, viewer);
            case NETHERITE_KEY -> {
                for (ItemStack item : matrix) {
                    if (item != null && !item.getType().isAir() && DIAMOND_ID.equals(identify.apply(item))) {
                        ItemStack upgraded = factory.apply(NETHERITE_ID, viewer);
                        if (upgraded != null) carryOver(item, upgraded);
                        yield upgraded;
                    }
                }
                yield null;
            }
            default -> null;
        };
    }

    /** Like a smithing table: the upgrade keeps enchantments (vanilla and custom) and wear. */
    private void carryOver(ItemStack from, ItemStack to) {
        to.addUnsafeEnchantments(from.getEnchantments());
        customEnchants.accept(from, to);
        if (from.getItemMeta() instanceof Damageable old && old.hasDamage() && to.getItemMeta() instanceof Damageable meta) {
            meta.setDamage(old.getDamage());
            to.setItemMeta(meta);
        }
    }

    private @Nullable String keyOf(@Nullable Recipe recipe) {
        if (!(recipe instanceof Keyed keyed)) return null;
        NamespacedKey key = keyed.getKey();
        if (!key.getNamespace().equals(new NamespacedKey(plugin, "x").getNamespace())) return null;
        return key.getKey().startsWith("dagger_") ? key.getKey() : null;
    }

    /** ExecutableItems' public API (com.ssomar.score.api.executableitems), reached by reflection: no build dependency. */
    private static final class ExecutableItemsBridge {
        private static final String API = "com.ssomar.score.api.executableitems.ExecutableItemsAPI";
        private final Plugin plugin;
        private boolean warned;

        ExecutableItemsBridge(Plugin plugin) {
            this.plugin = plugin;
        }

        private @Nullable Class<?> api() throws ClassNotFoundException {
            Plugin ei = Bukkit.getPluginManager().getPlugin("ExecutableItems");
            if (ei == null || !ei.isEnabled()) return null;
            return Class.forName(API, true, ei.getClass().getClassLoader());
        }

        @Nullable ItemStack build(String id, @Nullable Player viewer) {
            try {
                Class<?> api = api();
                if (api == null) return null;
                var getManager = api.getMethod("getExecutableItemsManager");
                Object manager = getManager.invoke(null);
                if (manager == null) return null;
                Object found = getManager.getReturnType().getMethod("getExecutableItem", String.class).invoke(manager, id);
                if (!(found instanceof Optional<?> optional) || optional.isEmpty()) return null;
                Object item = optional.get();
                var type = Class.forName("com.ssomar.score.api.executableitems.config.ExecutableItemInterface",
                        true, api.getClassLoader());
                Object stack = type.getMethod("buildItem", int.class, Optional.class)
                        .invoke(item, 1, Optional.ofNullable(viewer));
                return stack instanceof ItemStack built && !built.getType().isAir() ? built : null;
            } catch (ReflectiveOperationException | LinkageError failure) {
                warn(failure);
                return null;
            }
        }

        @Nullable String id(ItemStack stack) {
            try {
                Class<?> api = api();
                if (api == null) return null;
                var lookup = api.getMethod("getExecutableItemObject", ItemStack.class);
                Object found = lookup.invoke(null, stack);
                Class<?> type = lookup.getReturnType();
                if (found == null || !Boolean.TRUE.equals(type.getMethod("isValid").invoke(found))) return null;
                var getConfig = type.getMethod("getConfig");
                Object config = getConfig.invoke(found);
                return (String) getConfig.getReturnType().getMethod("getId").invoke(config);
            } catch (ReflectiveOperationException | LinkageError | ClassCastException failure) {
                warn(failure);
                return null;
            }
        }

        private void warn(Throwable failure) {
            if (warned) return;
            warned = true;
            plugin.getLogger().warning("ExecutableItems API недоступен, крафты кинжалов не работают: " + failure);
        }
    }
}
