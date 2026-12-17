package me.lovelace.loveTweaks.listeners;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PendingOpensTest {

    private final AtomicLong now = new AtomicLong(1_000);
    private final PendingOpens pending = new PendingOpens(3000, now::get);
    private final UUID player = UUID.randomUUID();

    @Test
    void markedContainerIsFilteredOnce() {
        pending.mark(player, "w:1:64:2");
        assertTrue(pending.consume(player, List.of("w:1:64:2")));
        assertFalse(pending.consume(player, List.of("w:1:64:2")), "a mark is used once");
    }

    @Test
    void otherContainerIsNeverFilteredAndDropsTheMark() {
        pending.mark(player, "w:1:64:2");
        assertFalse(pending.consume(player, List.of("w:9:64:9")), "a player-owned chest next door stays untouched");
        assertFalse(pending.consume(player, List.of("w:1:64:2")), "the failed match dropped the mark");
    }

    @Test
    void staleMarkIsIgnored() {
        pending.mark(player, "k");
        now.addAndGet(3001);
        assertFalse(pending.consume(player, List.of("k")));
    }

    @Test
    void doubleChestMatchesEitherHalf() {
        pending.mark(player, "left");
        assertTrue(pending.consume(player, List.of("left", "right")));
    }

    @Test
    void forgetDropsTheMark() {
        pending.mark(player, "k");
        pending.forget(player);
        assertFalse(pending.consume(player, List.of("k")));
    }
}
