package me.lovelace.loveTweaks.listeners;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Runs a block scan of a freshly loaded chunk. Soulshale can fire ChunkLoadEvent for a chunk whose blocks it
 * cannot read at that moment ("Chunk unavailable for block read"), so a refused scan is tried again later.
 */
final class ChunkScanRetry {

    /** Ticks to wait before the second and the third attempt. */
    private static final long[] DELAYS = {1L, 20L};

    private ChunkScanRetry() {
    }

    static void run(Runnable scan, BooleanSupplier stillLoaded, BiConsumer<Long, Runnable> later,
                    Consumer<IllegalStateException> giveUp) {
        attempt(0, scan, stillLoaded, later, giveUp);
    }

    private static void attempt(int retry, Runnable scan, BooleanSupplier stillLoaded, BiConsumer<Long, Runnable> later,
                                Consumer<IllegalStateException> giveUp) {
        try {
            scan.run();
        } catch (IllegalStateException e) {
            if (retry >= DELAYS.length) {
                giveUp.accept(e);
                return;
            }
            later.accept(DELAYS[retry], () -> {
                // An unloaded chunk is not loaded back for this: its next load event scans it.
                if (stillLoaded.getAsBoolean()) {
                    attempt(retry + 1, scan, stillLoaded, later, giveUp);
                }
            });
        }
    }
}
