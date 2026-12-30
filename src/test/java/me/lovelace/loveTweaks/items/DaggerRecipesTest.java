package me.lovelace.loveTweaks.items;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.lang.reflect.Proxy;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DaggerRecipesTest {

    private static final Map<String, Material> ITEMS = Map.of(
            DaggerRecipes.IRON_ID, Material.IRON_SWORD,
            DaggerRecipes.DIAMOND_ID, Material.DIAMOND_SWORD,
            DaggerRecipes.NETHERITE_ID, Material.NETHERITE_SWORD);

    private Plugin plugin;
    private DaggerRecipes recipes;

    @BeforeEach
    void up() {
        MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("LoveTweaks");
        recipes = new DaggerRecipes(plugin,
                (id, viewer) -> dagger(id),
                item -> item.hasItemMeta() && item.getItemMeta().hasDisplayName() ? item.getItemMeta().getDisplayName() : null,
                (from, to) -> { });
        assertTrue(recipes.register());
    }

    @AfterEach
    void down() {
        MockBukkit.unmock();
    }

    @SuppressWarnings("deprecation")
    private static ItemStack dagger(String id) {
        ItemStack item = new ItemStack(ITEMS.get(id));
        var meta = item.getItemMeta();
        meta.setDisplayName(id);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack prepare(String key, ItemStack... matrix) {
        Recipe recipe = Bukkit.getRecipe(new NamespacedKey(plugin, key));
        assertNotNull(recipe);
        CraftingInventory inventory = (CraftingInventory) Bukkit.createInventory(null, InventoryType.WORKBENCH);
        ItemStack[] grid = new ItemStack[9];
        System.arraycopy(matrix, 0, grid, 0, matrix.length);
        inventory.setMatrix(grid);
        inventory.setResult(recipe.getResult());
        InventoryView view = (InventoryView) Proxy.newProxyInstance(InventoryView.class.getClassLoader(),
                new Class<?>[]{InventoryView.class}, (p, m, args) -> null);
        recipes.onPrepare(new PrepareItemCraftEvent(inventory, view, false) {
            @Override
            public Recipe getRecipe() {
                return recipe;
            }
        });
        return inventory.getResult();
    }

    @Test
    void plainDiamondSwordDoesNotUpgrade() {
        ItemStack result = prepare(DaggerRecipes.NETHERITE_KEY,
                new ItemStack(Material.DIAMOND_SWORD), new ItemStack(Material.NETHERITE_INGOT));
        assertNull(result);
    }

    @Test
    void diamondDaggerUpgradesAndKeepsEnchantments() {
        ItemStack old = dagger(DaggerRecipes.DIAMOND_ID);
        old.addUnsafeEnchantment(Enchantment.SHARPNESS, 3);
        ItemStack result = prepare(DaggerRecipes.NETHERITE_KEY, old, new ItemStack(Material.NETHERITE_INGOT));
        assertNotNull(result);
        assertEquals(Material.NETHERITE_SWORD, result.getType());
        assertEquals(3, result.getEnchantmentLevel(Enchantment.SHARPNESS));
    }

    @Test
    void ironAndDiamondCraftsAreRegistered() {
        assertNotNull(Bukkit.getRecipe(new NamespacedKey(plugin, DaggerRecipes.IRON_KEY)));
        assertNotNull(Bukkit.getRecipe(new NamespacedKey(plugin, DaggerRecipes.DIAMOND_KEY)));
    }

    @Test
    void guideShowsTheDiamondDaggerForTheUpgrade() {
        ItemStack shown = recipes.guideIngredient(DaggerRecipes.NETHERITE_KEY, Material.DIAMOND_SWORD);
        assertNotNull(shown);
        assertEquals(Material.DIAMOND_SWORD, shown.getType());
        assertNull(recipes.guideIngredient(DaggerRecipes.NETHERITE_KEY, Material.NETHERITE_INGOT));
        assertNull(recipes.guideIngredient(DaggerRecipes.IRON_KEY, Material.IRON_INGOT));
    }
}
