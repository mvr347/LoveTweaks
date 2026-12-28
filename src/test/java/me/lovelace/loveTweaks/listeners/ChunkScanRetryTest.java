package me.lovelace.loveTweaks.listeners;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkScanRetryTest {
    private final ArrayDeque<Runnable> scheduled = new ArrayDeque<>();
    private final List<IllegalStateException> failures = new ArrayList<>();
    private final AtomicInteger scans = new AtomicInteger();

    private void start(int failingScans, boolean stillLoaded) {
        ChunkScanRetry.run(() -> {
            if (scans.incrementAndGet() <= failingScans) {
                throw new IllegalStateException("Chunk unavailable for block read");
            }
        }, () -> stillLoaded, (delay, task) -> scheduled.add(task), failures::add);
        while (!scheduled.isEmpty()) {
            scheduled.poll().run();
        }
    }

    @Test
    void readableChunkIsScannedAtOnce() {
        start(0, true);
        assertEquals(1, scans.get());
        assertTrue(failures.isEmpty());
    }

    @Test
    void unreadableChunkIsScannedAgainLater() {
        start(1, true);
        assertEquals(2, scans.get());
        assertTrue(failures.isEmpty());
    }

    @Test
    void chunkThatUnloadedInBetweenIsLeftAlone() {
        start(1, false);
        assertEquals(1, scans.get());
        assertTrue(failures.isEmpty());
    }

    @Test
    void givesUpAfterTheLastDelayAndReportsOnce() {
        start(Integer.MAX_VALUE, true);
        assertEquals(3, scans.get());
        assertEquals(1, failures.size());
    }
}
