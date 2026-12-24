package me.lovelace.loveTweaks.listeners;

import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a piglin's barter throw is told apart from other items appearing next to a piglin. */
class BarterThrowTest {

    private static final Location PIGLIN = new Location(null, 10.3, 64.0, -5.7);
    private static final Vector THROW = new Vector(1, 0.4, -0.2).normalize().multiply(0.3f);

    private static Location above(double dx, double dy, double dz) {
        return PIGLIN.clone().add(dx, dy, dz);
    }

    @Test
    void theBarterThrowMatches() {
        assertTrue(LootFallbackListener.isBarterThrow(above(0, 1.49, 0), THROW, PIGLIN));
        // the piglin may have stepped a little between the throw and the spawn event
        assertTrue(LootFallbackListener.isBarterThrow(above(0.2, 1.49, -0.2), THROW, PIGLIN));
    }

    @Test
    void anotherSpeedIsNotABarter() {
        assertFalse(LootFallbackListener.isBarterThrow(above(0, 1.49, 0), new Vector(0.1, 0.2, 0.05), PIGLIN));
    }

    @Test
    void anItemBesideOrAtTheFeetIsNotABarter() {
        assertFalse(LootFallbackListener.isBarterThrow(above(0.6, 1.49, 0), THROW, PIGLIN));
        assertFalse(LootFallbackListener.isBarterThrow(above(0, 0.25, 0), THROW, PIGLIN));
        assertFalse(LootFallbackListener.isBarterThrow(above(0, 2.2, 0), THROW, PIGLIN));
    }
}
