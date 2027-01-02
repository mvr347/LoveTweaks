package me.lovelace.loveTweaks.enchantments;

import me.lovelace.loveTweaks.LoveTweaks;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CustomEnchantListener implements Listener {

    private final LoveTweaks plugin;
    private final CustomEnchantManager manager;

    // Track combo for Zhazhda Krovi
    private final Map<UUID, Integer> hitCombo = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastHit = new ConcurrentHashMap<>();

    // Track last backstab for Ten (Shadow)
    private final Map<UUID, Long> lastBackstabTime = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> lastBackstabTarget = new ConcurrentHashMap<>();

    /** «Бронеломщик»: until when the victim counts as wearing {@code armor} points less. */
    private record Broken(long until, double armor) {}

    private final Map<UUID, Broken> broken = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> bleeding = new ConcurrentHashMap<>();

    public CustomEnchantListener(@NotNull LoveTweaks plugin, @NotNull CustomEnchantManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!plugin.getLoveTweaksConfig().isCustomEnchantmentsEnabled()) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity victim)) {
            return;
        }

        // Victim side first: «Твёрдость» adds armor, an active «Бронеломщик» takes it away, whoever attacks.
        shiftArmor(event, victim);

        ItemStack weapon = attacker.getInventory().getItemInMainHand();
        if (weapon.getType().isAir()) {
            return;
        }

        int bronelom = manager.getLevel(weapon, CustomEnchantType.BRONELOM);
        if (bronelom > 0) {
            broken.put(victim.getUniqueId(), new Broken(System.currentTimeMillis() + 5000, bronelom * 2.0));
        }
        int bleed = manager.getLevel(weapon, CustomEnchantType.KROVOTOCHENIE);
        if (bleed > 0) {
            bleed(victim, bleed);
        }

        // 1. Изнурение (Mining Fatigue on hit)
        int iznurenie = manager.getLevel(weapon, CustomEnchantType.IZNURENIE);
        if (iznurenie > 0) {
            int amplifier = iznurenie - 1;
            int duration = iznurenie == 1 ? 60 : 70; // 3.0s / 3.5s
            victim.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, duration, amplifier));
        }

        // 2. Сокрушение (Armor ignoring bonus damage)
        int socrushenie = manager.getLevel(weapon, CustomEnchantType.SOCRUSHENIE);
        if (socrushenie > 0) {
            double ignore = socrushenie == 1 ? 2.0 : 3.0;
            AttributeInstance armor = victim.getAttribute(Attribute.ARMOR);
            AttributeInstance toughness = victim.getAttribute(Attribute.ARMOR_TOUGHNESS);
            event.setDamage(event.getDamage() * crushMultiplier(
                    armor != null ? armor.getValue() : 0,
                    toughness != null ? toughness.getValue() : 0,
                    event.getDamage(), ignore));
        }

        // 3. Раскол (Shield strike weakness / slowness / freeze)
        int raskol = manager.getLevel(weapon, CustomEnchantType.RASKOL);
        if (raskol > 0 && victim instanceof Player target && target.isBlocking()) {
            if (raskol == 1) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 40, 0));
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 0));
            } else {
                target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 50, 0));
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1));
                target.setFreezeTicks(Math.max(target.getFreezeTicks(), 40) + 40);
            }
            target.getWorld().playSound(target.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.0f, 0.8f);
        }

        // 4. Удар исподтишка (Backstab bonus damage)
        int backstab = manager.getLevel(weapon, CustomEnchantType.UDAR_ISPODTISHKA);
        boolean backstabHit = isBackstab(attacker, victim);
        if (backstabHit) {
            lastBackstabTime.put(attacker.getUniqueId(), System.currentTimeMillis());
            lastBackstabTarget.put(attacker.getUniqueId(), victim.getUniqueId());

            if (backstab > 0) {
                double multiplier = backstab == 1 ? 1.4 : 1.7;
                event.setDamage(event.getDamage() * multiplier);

                if (backstab == 2) {
                    event.setDamage(event.getDamage() + 0.8);
                }

                victim.getWorld().spawnParticle(Particle.CRIT, victim.getLocation().add(0, 1, 0), 15, 0.2, 0.2, 0.2, 0.1);
                victim.getWorld().playSound(victim.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.0f, 1.2f);
            }
        }

        // 5. Кровопийца (Lifesteal on critical strike, mutually exclusive with Zhazhda Krovi)
        int krovopiyca = manager.getLevel(weapon, CustomEnchantType.KROVOPIYCA);
        int zhazhda = manager.getLevel(weapon, CustomEnchantType.ZHAZHDA_KROVI);

        if (krovopiyca > 0 && zhazhda <= 0 && event.isCritical()) {
            AttributeInstance maxHpAttr = attacker.getAttribute(Attribute.MAX_HEALTH);
            double maxHp = maxHpAttr != null ? maxHpAttr.getValue() : 20.0;
            attacker.setHealth(Math.min(maxHp, attacker.getHealth() + 1.0)); // 0.5 hearts = 1.0 HP
            attacker.getWorld().spawnParticle(Particle.HEART, attacker.getLocation().add(0, 1.5, 0), 3, 0.2, 0.2, 0.2, 0.05);
        }

        // 6. Жажда крови (Hit combo grants Regeneration, mutually exclusive with Krovopiyca)
        if (zhazhda > 0 && krovopiyca <= 0) {
            UUID uuid = attacker.getUniqueId();
            long now = System.currentTimeMillis();

            if (now - lastHit.getOrDefault(uuid, 0L) > 2500) {
                hitCombo.put(uuid, 0);
            }

            int combo = hitCombo.getOrDefault(uuid, 0) + 1;
            hitCombo.put(uuid, combo);
            lastHit.put(uuid, now);

            if (combo >= 4) {
                int amplifier = zhazhda - 1;
                attacker.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 60, amplifier));
                attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.8f);
                hitCombo.put(uuid, 0);
            }
        }
    }

    /** Blows of mobs must meet «Твёрдость» too; player blows are handled with the weapon effects. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMobDamage(EntityDamageByEntityEvent event) {
        if (plugin.getLoveTweaksConfig().isCustomEnchantmentsEnabled()
                && !(event.getDamager() instanceof Player) && event.getEntity() instanceof Player victim) {
            shiftArmor(event, victim);
        }
    }

    private void shiftArmor(EntityDamageByEntityEvent event, LivingEntity victim) {
        double shift = 0;
        if (victim instanceof Player player) {
            ItemStack chest = player.getInventory().getChestplate();
            if (chest != null && manager.getLevel(chest, CustomEnchantType.TVERDOST) > 0) shift += 4;
        }
        Broken debuff = broken.get(victim.getUniqueId());
        if (debuff != null) {
            if (debuff.until() < System.currentTimeMillis()) broken.remove(victim.getUniqueId());
            else shift -= debuff.armor();
        }
        if (shift == 0) return;
        AttributeInstance armor = victim.getAttribute(Attribute.ARMOR);
        AttributeInstance toughness = victim.getAttribute(Attribute.ARMOR_TOUGHNESS);
        event.setDamage(event.getDamage() * armorShift(
                armor != null ? armor.getValue() : 0,
                toughness != null ? toughness.getValue() : 0,
                event.getDamage(), shift));
    }

    /** Three ticks of damage; a new hit starts over instead of stacking. */
    private void bleed(LivingEntity victim, int level) {
        UUID id = victim.getUniqueId();
        double amount = level == 1 ? 1.0 : 2.0;
        long period = level == 1 ? 40L : 30L;
        BukkitTask old = bleeding.remove(id);
        if (old != null) old.cancel();
        int[] left = {3};
        bleeding.put(id, plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (left[0]-- <= 0 || victim.isDead() || !victim.isValid()) {
                BukkitTask done = bleeding.remove(id);
                if (done != null) done.cancel();
                return;
            }
            victim.damage(amount);
        }, period, period));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        stopEffects(event.getEntity().getUniqueId());
        handleDeath(event.getEntity());
    }

    private void stopEffects(UUID id) {
        broken.remove(id);
        BukkitTask task = bleeding.remove(id);
        if (task != null) task.cancel();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            handleDeath(event.getEntity());
        }
    }

    private void handleDeath(LivingEntity victim) {
        if (!plugin.getLoveTweaksConfig().isCustomEnchantmentsEnabled()) {
            return;
        }
        Player killer = victim.getKiller();
        if (killer == null) {
            return;
        }

        ItemStack weapon = killer.getInventory().getItemInMainHand();
        int ten = manager.getLevel(weapon, CustomEnchantType.TEN);
        if (ten <= 0) {
            return;
        }

        // Check if killed via backstab (either directly or within last 2 seconds)
        Long backstabTime = lastBackstabTime.get(killer.getUniqueId());
        UUID targetId = lastBackstabTarget.get(killer.getUniqueId());

        boolean wasBackstab = (targetId != null && targetId.equals(victim.getUniqueId())
                && backstabTime != null && (System.currentTimeMillis() - backstabTime) < 2000)
                || isBackstab(killer, victim);

        if (wasBackstab) {
            int duration = ten == 1 ? 60 : 100; // 3.0s / 5.0s
            killer.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, duration, 0));
            killer.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, killer.getLocation().add(0, 1, 0), 10, 0.3, 0.5, 0.3, 0.02);
            killer.getWorld().playSound(killer.getLocation(), Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.0f, 1.2f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    @SuppressWarnings("deprecation")
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!plugin.getLoveTweaksConfig().isCustomEnchantmentsEnabled()) {
            return;
        }
        AnvilInventory inv = event.getInventory();
        ItemStack left = inv.getItem(0);
        ItemStack right = inv.getItem(1);

        if (left == null || right == null || left.getType().isAir() || right.getType().isAir()) {
            return;
        }

        Map<CustomEnchantType, Integer> rightEnchants = manager.getEnchantments(right);
        if (rightEnchants.isEmpty()) {
            // Check if left has custom enchantments and right is repairing it
            if (manager.hasAnyCustomEnchant(left)) {
                ItemStack result = event.getResult();
                if (result != null) {
                    // Reapply custom enchantments from left to result so they aren't lost
                    for (Map.Entry<CustomEnchantType, Integer> entry : manager.getEnchantments(left).entrySet()) {
                        manager.applyEnchantment(result, entry.getKey(), entry.getValue());
                    }
                    event.setResult(result);
                }
            }
            return;
        }

        // Determine if left is an applicable target
        boolean isBookToBook = manager.isBook(left) && manager.isBook(right);
        boolean isTargetValid = isBookToBook
                || rightEnchants.keySet().stream().allMatch(t -> manager.isApplicable(t, left));

        if (!isTargetValid) {
            return;
        }

        // Paper may hand over null or an AIR stack when vanilla produces no result
        ItemStack base = (event.getResult() != null && !event.getResult().getType().isAir())
                ? event.getResult().clone() : left.clone();
        Map<CustomEnchantType, Integer> leftEnchants = manager.getEnchantments(left);
        Map<CustomEnchantType, Integer> combined = new HashMap<>(leftEnchants);

        int cost = 1;
        try {
            if (event.getView() instanceof org.bukkit.inventory.view.AnvilView anvilView) {
                cost = Math.max(1, anvilView.getRepairCost());
            } else {
                cost = Math.max(1, inv.getRepairCost());
            }
        } catch (Throwable ignored) {
            cost = Math.max(1, inv.getRepairCost());
        }
        boolean modified = false;

        for (Map.Entry<CustomEnchantType, Integer> entry : rightEnchants.entrySet()) {
            CustomEnchantType type = entry.getKey();
            int rightLevel = entry.getValue();

            // Check if applicable
            if (!manager.isApplicable(type, base)) {
                continue;
            }

            // Check mutual exclusion with already existing enchants on left item
            boolean conflict = false;
            for (CustomEnchantType existing : combined.keySet()) {
                if (manager.areMutuallyExclusive(type, existing)) {
                    conflict = true;
                    break;
                }
            }
            if (conflict) {
                continue;
            }

            int leftLevel = combined.getOrDefault(type, 0);
            int resultLevel;
            if (leftLevel == 0) {
                resultLevel = rightLevel;
            } else if (leftLevel == rightLevel) {
                resultLevel = Math.min(type.getMaxLevel(), leftLevel + 1);
            } else {
                resultLevel = Math.max(leftLevel, rightLevel);
            }

            combined.put(type, resultLevel);
            cost += resultLevel * 2;
            modified = true;
        }

        if (modified) {
            for (Map.Entry<CustomEnchantType, Integer> entry : combined.entrySet()) {
                manager.applyEnchantment(base, entry.getKey(), entry.getValue());
            }
            event.setResult(base);
            final int finalCost = cost;
            try {
                if (event.getView() instanceof org.bukkit.inventory.view.AnvilView anvilView) {
                    anvilView.setRepairCost(finalCost);
                } else {
                    inv.setRepairCost(finalCost);
                }
            } catch (Throwable ignored) {
                inv.setRepairCost(finalCost);
            }
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                try {
                    if (event.getView() instanceof org.bukkit.inventory.view.AnvilView anvilView) {
                        anvilView.setRepairCost(finalCost);
                    } else {
                        inv.setRepairCost(finalCost);
                    }
                } catch (Throwable ignored) {}
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareGrindstone(PrepareGrindstoneEvent event) {
        if (!plugin.getLoveTweaksConfig().isCustomEnchantmentsEnabled()) {
            return;
        }
        ItemStack result = event.getResult();
        ItemStack upper = event.getInventory().getItem(0);
        ItemStack lower = event.getInventory().getItem(1);

        if (result != null) {
            if (manager.hasAnyCustomEnchant(result)) {
                manager.removeAllCustomEnchantments(result);
                event.setResult(result);
            }
        } else {
            ItemStack source = (upper != null && !upper.getType().isAir()) ? upper : lower;
            if (source != null && manager.hasAnyCustomEnchant(source)) {
                ItemStack disenchanted;
                if (manager.isBook(source)) {
                    disenchanted = new ItemStack(org.bukkit.Material.BOOK);
                } else {
                    disenchanted = source.clone();
                    manager.removeAllCustomEnchantments(disenchanted);
                }
                event.setResult(disenchanted);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        stopEffects(id);
        hitCombo.remove(id);
        lastHit.remove(id);
        lastBackstabTime.remove(id);
        lastBackstabTarget.remove(id);
    }

    /**
     * True when {@code attacker} stands behind {@code victim}. Only the horizontal plane counts: the victim's facing is taken from its
     * yaw. Before 2026-12-20 the full 3D direction was used, so a victim looking down 60 degrees or more (mining, bridging, a steep
     * slope) could never be backstabbed, and neither could one hit from higher or lower ground.
     */
    public static boolean isBackstab(@NotNull Player attacker, @NotNull LivingEntity victim) {
        Location a = attacker.getLocation(), v = victim.getLocation();
        return isBehind(v.getX() - a.getX(), v.getZ() - a.getZ(), v.getYaw());
    }

    /** Share of damage that survives the armor, by the vanilla formula (1 - reduction). */
    public static double armorTaken(double armor, double toughness, double damage) {
        double defence = Math.min(20.0, Math.max(armor / 5.0, armor - damage / (2.0 + toughness / 4.0)));
        return 1.0 - defence / 25.0;
    }

    /** Factor for the base damage so that the target takes as much as if it wore {@code shift} more armor points. */
    public static double armorShift(double armor, double toughness, double damage, double shift) {
        if (damage <= 0) {
            return 1.0;
        }
        return armorTaken(Math.max(0.0, armor + shift), toughness, damage) / armorTaken(armor, toughness, damage);
    }

    /**
     * How much the base damage must grow so that the target takes as much as if it wore {@code ignore} fewer armor points.
     * One is returned when there is no armor to ignore.
     */
    public static double crushMultiplier(double armor, double toughness, double damage, double ignore) {
        if (armor <= 0 || damage <= 0) {
            return 1.0;
        }
        double reduced = Math.max(0.0, armor - ignore);
        return armorTaken(reduced, toughness, damage) / armorTaken(armor, toughness, damage);
    }

    /** Pure part of {@link #isBackstab}: (dx, dz) points from the attacker to the victim, {@code victimYaw} is the victim's yaw in degrees. */
    public static boolean isBehind(double dx, double dz, float victimYaw) {
        double length = Math.hypot(dx, dz);
        if (length < 1.0E-2) {
            return false; // standing in each other: no side to speak of
        }
        double yaw = Math.toRadians(victimYaw);
        double facingX = -Math.sin(yaw), facingZ = Math.cos(yaw);
        return (dx / length) * facingX + (dz / length) * facingZ > 0.5;
    }
}
