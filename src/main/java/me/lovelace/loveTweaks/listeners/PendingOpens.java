package me.lovelace.loveTweaks.listeners;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Remembers, for a few seconds, that a player clicked a container which still had an unopened loot table, so that the
 * inventory-open fallback filters exactly that container and no player-owned chest. Main thread only.
 */
final class PendingOpens {

    private record Mark(String key, long at) {
    }

    private final long ttlMs;
    private final LongSupplier clock;
    private final Map<UUID, Mark> marks = new HashMap<>();

    PendingOpens(long ttlMs, LongSupplier clock) {
        this.ttlMs = ttlMs;
        this.clock = clock;
    }

    void mark(UUID player, String key) {
        marks.put(player, new Mark(key, clock.getAsLong()));
    }

    /** True once per mark: it must be fresh and name one of {@code keys}. A mark is dropped whether or not it matched. */
    boolean consume(UUID player, Collection<String> keys) {
        Mark mark = marks.remove(player);
        return mark != null && clock.getAsLong() - mark.at <= ttlMs && keys.contains(mark.key);
    }

    void forget(UUID player) {
        marks.remove(player);
    }
}
