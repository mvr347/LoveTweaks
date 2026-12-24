package me.lovelace.loveTweaks.listeners;

import me.lovelace.loveTweaks.LoveTweaks;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Piglin;
import org.bukkit.event.block.Action;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.Lootable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * Applies the loot filters (vanilla brewing stands and potions, forbidden enchantments) when the core never fires
 * {@code LootGenerateEvent} (Soulshale). A click on a container that still has a loot table marks the player; the loot is
 * generated while the container opens, so the matching {@code InventoryOpenEvent} filters it once. Player-owned
 * containers never carry a loot table, so they are never touched. On Paper both paths run and the second finds nothing to do.
 */
public final class LootFallbackListener implements Listener {

    private static final long MARK_TTL_MS = 3000L;

    private final LoveTweaks plugin;
    private final BrewingListener brewing;
    private final EnchantmentListener enchantments;
    private final PendingOpens pending = new PendingOpens(MARK_TTL_MS, System::currentTimeMillis);

    public LootFallbackListener(LoveTweaks plugin, BrewingListener brewing, EnchantmentListener enchantments) {
        this.plugin = plugin;
        this.brewing = brewing;
        this.enchantments = enchantments;
    }

    private boolean anyFilterOn() {
        var cfg = plugin.getLoveTweaksConfig();
        return cfg.isDisableBrewingStandWorld() || cfg.isDisablePotionNaturalDrops()
                || cfg.isDisableAllEnchantments() || cfg.isDisableMending();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null || !anyFilterOn()) return;
        Block block = event.getClickedBlock();
        BlockState state = block.getState(false);
        if (hasLoot(state)) pending.mark(event.getPlayer().getUniqueId(), blockKey(block));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!anyFilterOn()) return;
        if (event.getRightClicked() instanceof Lootable lootable && lootable.hasLootTable()) {
            pending.mark(event.getPlayer().getUniqueId(), event.getRightClicked().getUniqueId().toString());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!anyFilterOn()) return;
        Inventory inventory = event.getInventory();
        if (!pending.consume(event.getPlayer().getUniqueId(), keysOf(inventory.getHolder(false)))) return;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null) continue;
            if (brewing.isLootRemoved(item)) {
                inventory.setItem(slot, null);
            } else if (enchantments.stripLootEnchants(item)) {
                inventory.setItem(slot, item);
            }
        }
    }

    /**
     * Piglin bartering without {@code PiglinBarterEvent} (Soulshale never fires it): the thrown potion still passes
     * {@code ItemSpawnEvent}, where it is recognised by how the barter throws it. On Paper the barter event has already
     * removed the potion, so this finds nothing.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBarterThrow(ItemSpawnEvent event) {
        if (!plugin.getLoveTweaksConfig().isDisablePotionNaturalDrops()) return;
        Item item = event.getEntity();
        if (item.getThrower() != null || !BrewingListener.isVanillaPotion(item.getItemStack())) return;
        Location at = event.getLocation();
        Vector velocity = item.getVelocity();
        for (Entity near : at.getWorld().getNearbyEntities(at, 0.5, 2.0, 0.5)) {
            if (near instanceof Piglin piglin && piglin.isAdult() && isBarterThrow(at, velocity, piglin.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /**
     * Vanilla's {@code throwItem} of an adult piglin: the item starts in the piglin's own column, 0.3 below its eyes
     * (about 1.49 above the feet), with a speed of exactly 0.3. A death drop, a dispenser or a broken block next to a
     * piglin does not match all three.
     */
    static boolean isBarterThrow(Location item, Vector velocity, Location piglin) {
        double dx = item.getX() - piglin.getX();
        double dz = item.getZ() - piglin.getZ();
        double height = item.getY() - piglin.getY();
        return dx * dx + dz * dz <= 0.35 * 0.35
                && height >= 1.2 && height <= 1.7
                && Math.abs(velocity.length() - 0.3) <= 0.002;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.forget(event.getPlayer().getUniqueId());
    }

    private static boolean hasLoot(BlockState state) {
        if (state instanceof Lootable lootable && lootable.hasLootTable()) return true;
        if (state instanceof Chest chest && chest.getInventory().getHolder(false) instanceof DoubleChest dc) {
            return halfHasLoot(dc.getLeftSide(false)) || halfHasLoot(dc.getRightSide(false));
        }
        return false;
    }

    private static boolean halfHasLoot(InventoryHolder half) {
        return half instanceof Lootable lootable && lootable.hasLootTable();
    }

    private static List<String> keysOf(InventoryHolder holder) {
        List<String> keys = new ArrayList<>(2);
        if (holder instanceof DoubleChest dc) {
            addBlockKey(keys, dc.getLeftSide(false));
            addBlockKey(keys, dc.getRightSide(false));
        } else if (holder instanceof BlockState state) {
            keys.add(blockKey(state.getBlock()));
        } else if (holder instanceof Entity entity) {
            keys.add(entity.getUniqueId().toString());
        }
        return keys;
    }

    private static void addBlockKey(List<String> keys, InventoryHolder half) {
        if (half instanceof BlockState state) keys.add(blockKey(state.getBlock()));
    }

    private static String blockKey(Block block) {
        Location l = block.getLocation();
        return block.getWorld().getUID() + ":" + l.getBlockX() + ":" + l.getBlockY() + ":" + l.getBlockZ();
    }

    /**
     * Villager trades without {@code VillagerAcquireTradeEvent} (Soulshale): offers the server forbids are removed
     * when a player starts trading, before the window shows them. Removing an offer is idempotent, so on Paper (where
     * the event already cancelled them) this finds nothing.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTradeInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof org.bukkit.entity.AbstractVillager villager) stripTrades(villager);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTradeOpen(InventoryOpenEvent event) {
        if (event.getInventory() instanceof org.bukkit.inventory.MerchantInventory merchant
                && merchant.getMerchant() instanceof org.bukkit.entity.AbstractVillager villager) {
            stripTrades(villager);
        }
    }

    private void stripTrades(org.bukkit.entity.AbstractVillager villager) {
        if (!anyFilterOn()) return;
        List<org.bukkit.inventory.MerchantRecipe> all = villager.getRecipes();
        List<org.bukkit.inventory.MerchantRecipe> kept = new ArrayList<>(all.size());
        for (org.bukkit.inventory.MerchantRecipe r : all) {
            if (!brewing.isTradeRemoved(r) && !enchantments.isTradeRemoved(r)) kept.add(r);
        }
        if (kept.size() != all.size()) villager.setRecipes(kept);
    }
}
