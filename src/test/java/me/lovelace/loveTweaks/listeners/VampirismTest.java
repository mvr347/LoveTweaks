package me.lovelace.loveTweaks.listeners;

import me.lovelace.loveTweaks.enchantments.CustomEnchantListener;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class VampirismTest {

    @Test
    void tenBlowsThenNothing() {
        var vampirism = new VampirismListener(() -> 0L);
        var player = UUID.randomUUID();
        assertEquals(0, vampirism.take(player));
        vampirism.drink(player);
        for (int i = 0; i < 10; i++) assertEquals(4.0, vampirism.take(player), "blow " + i);
        assertEquals(0, vampirism.take(player));
    }

    @Test
    void itRunsOutAfterTwoMinutes() {
        var now = new AtomicLong();
        var vampirism = new VampirismListener(now::get);
        var player = UUID.randomUUID();
        vampirism.drink(player);
        now.set(120_001);
        assertEquals(0, vampirism.take(player));
    }

    @Test
    void moreArmorMeansLessDamageAndLessMeansMore() {
        assertTrue(CustomEnchantListener.armorShift(10, 0, 6, 4) < 1.0);
        assertTrue(CustomEnchantListener.armorShift(10, 0, 6, -4) > 1.0);
        assertEquals(1.0, CustomEnchantListener.armorShift(0, 0, 6, -4), 1e-9);
    }
}
