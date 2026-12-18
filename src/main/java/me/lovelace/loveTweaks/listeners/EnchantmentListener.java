package me.lovelace.loveTweaks.listeners;

import me.lovelace.loveTweaks.LoveTweaks;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.VillagerAcquireTradeEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashSet;
import java.util.Map;

public class EnchantmentListener implements Listener {

    private final LoveTweaks plugin;

    public EnchantmentListener(LoveTweaks plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onEnchantItem(EnchantItemEvent event) {
        if (plugin.getLoveTweaksConfig().isDisableAllEnchantments()) {
            event.setCancelled(true);
            return;
        }
        if (plugin.getLoveTweaksConfig().isDisableMending()) {
            // Remove Mending from the enchantments offered
            event.getEnchantsToAdd().remove(Enchantment.MENDING);
        }
    }

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (plugin.getLoveTweaksConfig().isDisableAllEnchantments()) {
            event.setResult(null); // No result if all enchantments are disabled
            return;
        }
        if (plugin.getLoveTweaksConfig().isDisableMending()) {
            ItemStack result = event.getResult();
            if (result != null) {
                ItemMeta meta = result.getItemMeta();
                if (meta != null) {
                    if (meta.hasEnchant(Enchantment.MENDING)) {
                        meta.removeEnchant(Enchantment.MENDING);
                        result.setItemMeta(meta);
                    }
                    // For enchanted books
                    if (meta instanceof EnchantmentStorageMeta esMeta) {
                        if (esMeta.hasStoredEnchant(Enchantment.MENDING)) {
                            esMeta.removeStoredEnchant(Enchantment.MENDING);
                            result.setItemMeta(esMeta);
                        }
                    }
                }
            }
        }
    }

    @EventHandler
    public void onLootGenerate(LootGenerateEvent event) {
        for (ItemStack item : event.getLoot()) {
            stripLootEnchants(item);
        }
    }

    /**
     * Removes the enchantments the server forbids from a looted item (all of them, or only Mending), on the item and in
     * a book's stored enchantments. Shared by the loot event and by {@code LootFallbackListener}. True when it changed the item.
     */
    public boolean stripLootEnchants(ItemStack item) {
        if (item == null) return false;
        boolean all = plugin.getLoveTweaksConfig().isDisableAllEnchantments();
        if (!all && !plugin.getLoveTweaksConfig().isDisableMending()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        boolean changed = false;
        if (all) {
            for (Enchantment enchantment : new HashSet<>(meta.getEnchants().keySet())) {
                meta.removeEnchant(enchantment);
                changed = true;
            }
            if (meta instanceof EnchantmentStorageMeta esMeta) {
                for (Enchantment enchantment : new HashSet<>(esMeta.getStoredEnchants().keySet())) {
                    esMeta.removeStoredEnchant(enchantment);
                    changed = true;
                }
            }
        } else {
            if (meta.hasEnchant(Enchantment.MENDING)) {
                meta.removeEnchant(Enchantment.MENDING);
                changed = true;
            }
            if (meta instanceof EnchantmentStorageMeta esMeta && esMeta.hasStoredEnchant(Enchantment.MENDING)) {
                esMeta.removeStoredEnchant(Enchantment.MENDING);
                changed = true;
            }
        }
        if (changed) item.setItemMeta(meta);
        return changed;
    }

    @EventHandler
    public void onPlayerFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        if (!plugin.getLoveTweaksConfig().isDisableMending() && !plugin.getLoveTweaksConfig().isDisableAllEnchantments()) return;
        if (!(event.getCaught() instanceof Item caughtItem)) return;

        ItemStack stack = caughtItem.getItemStack();
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;

        boolean changed = false;
        if (meta instanceof EnchantmentStorageMeta esMeta) {
            if (plugin.getLoveTweaksConfig().isDisableAllEnchantments()) {
                for (Enchantment ench : new HashSet<>(esMeta.getStoredEnchants().keySet())) {
                    esMeta.removeStoredEnchant(ench);
                }
                changed = true;
            } else if (esMeta.hasStoredEnchant(Enchantment.MENDING)) {
                esMeta.removeStoredEnchant(Enchantment.MENDING);
                changed = true;
            }
            if (changed) stack.setItemMeta(esMeta);
        } else {
            if (plugin.getLoveTweaksConfig().isDisableAllEnchantments()) {
                for (Enchantment ench : new HashSet<>(meta.getEnchants().keySet())) {
                    meta.removeEnchant(ench);
                }
                changed = true;
            } else if (meta.hasEnchant(Enchantment.MENDING)) {
                meta.removeEnchant(Enchantment.MENDING);
                changed = true;
            }
            if (changed) stack.setItemMeta(meta);
        }
        if (changed) caughtItem.setItemStack(stack);
    }

    @EventHandler
    public void onVillagerAcquireTrade(VillagerAcquireTradeEvent event) {
        if (isTradeRemoved(event.getRecipe())) event.setCancelled(true);
    }

    /** True when a villager trade offers an enchanted item or a book with enchantments the server forbids. */
    public boolean isTradeRemoved(MerchantRecipe recipe) {
        ItemStack result = recipe == null ? null : recipe.getResult();
        if (result == null || !result.hasItemMeta()) return false;
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return false;

        if (plugin.getLoveTweaksConfig().isDisableAllEnchantments()) {
            if (meta.hasEnchants()) return true; // an enchanted item
            if (meta instanceof EnchantmentStorageMeta esMeta && !esMeta.getStoredEnchants().isEmpty()) {
                return true; // an enchanted book
            }
        }
        if (plugin.getLoveTweaksConfig().isDisableMending()) {
            if (meta.hasEnchant(Enchantment.MENDING)) return true;
            return meta instanceof EnchantmentStorageMeta esMeta && esMeta.hasStoredEnchant(Enchantment.MENDING);
        }
        return false;
    }
}
