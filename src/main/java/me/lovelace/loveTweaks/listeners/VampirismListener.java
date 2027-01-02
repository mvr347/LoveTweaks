package me.lovelace.loveTweaks.listeners;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * The vampire potion. The ExecutableItems bottle is gone once drunk, so the effect lives here and the item only runs
 * {@code /lovetweaksadmin vampirism <player>}.
 */
public final class VampirismListener implements Listener {
    private static final int HITS = 10;
    private static final long DURATION_MILLIS = 120_000;
    private static final double HEAL = 4.0;

    private static final class Charge {
        private int hits = HITS;
        private final long until;

        private Charge(long until) {
            this.until = until;
        }
    }

    private final Map<UUID, Charge> charges = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    public VampirismListener() {
        this(System::currentTimeMillis);
    }

    VampirismListener(LongSupplier clock) {
        this.clock = clock;
    }

    /** A new bottle starts over: ten blows within two minutes. */
    public void drink(UUID player) {
        charges.put(player, new Charge(clock.getAsLong() + DURATION_MILLIS));
    }

    /** Health to restore for this blow, spending one charge; zero when nothing is active. */
    double take(UUID player) {
        Charge charge = charges.get(player);
        if (charge == null) return 0;
        if (charge.until < clock.getAsLong() || charge.hits <= 0) {
            charges.remove(player);
            return 0;
        }
        if (--charge.hits == 0) charges.remove(player);
        return HEAL;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof LivingEntity)) return;
        double heal = take(player.getUniqueId());
        if (heal <= 0) return;
        AttributeInstance max = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(Math.min(max != null ? max.getValue() : 20.0, player.getHealth() + heal));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        charges.remove(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        charges.remove(event.getPlayer().getUniqueId());
    }
}
