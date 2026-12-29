package me.lovelace.loveTweaks.utils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A data pack that hides every vanilla advancement, so the server never checks their criteria.
 * Cancelling the criterion event instead made the game try the same grant again and again.
 * Only the pack this class wrote is ever removed. The server reads data packs at start.
 */
public final class AdvancementPack {

    public static final String FOLDER = "lovetweaks_no_advancements";

    // The format range is wide on purpose: the filter section has not changed between versions.
    static final String MCMETA = """
            {
              "pack": {
                "description": "LoveTweaks: vanilla advancements are off",
                "min_format": 101,
                "max_format": 1000
              },
              "filter": {
                "block": [ { "namespace": "minecraft", "path": "advancement/.*" } ]
              }
            }
            """;

    /** The whole description field, as written above, marks the pack as ours. */
    private static final String MARK = "\"description\": \"LoveTweaks: vanilla advancements are off\"";

    /** {@code FOREIGN}: the folder holds a pack this class did not write; it is left alone. */
    public enum Change { NONE, ADDED, REMOVED, FOREIGN }

    private AdvancementPack() {}

    /** The folder holding {@code level.dat}: the world folder itself or one of its parents. */
    public static Path levelFolder(Path worldFolder) {
        for (Path path = worldFolder.toAbsolutePath(); path != null; path = path.getParent()) {
            if (Files.isRegularFile(path.resolve("level.dat"))) {
                return path;
            }
        }
        return null;
    }

    /** Writes the pack when advancements are off and removes it when they are on. */
    public static Change sync(Path levelFolder, boolean disabled) throws IOException {
        Path pack = levelFolder.resolve("datapacks").resolve(FOLDER);
        Path meta = pack.resolve("pack.mcmeta");
        String present = Files.isRegularFile(meta) ? Files.readString(meta, StandardCharsets.UTF_8) : null;
        if (present != null && !present.contains(MARK)) {
            return Change.FOREIGN;
        }
        if (disabled) {
            if (MCMETA.equals(present)) {
                return Change.NONE;
            }
            Files.createDirectories(pack);
            Files.writeString(meta, MCMETA, StandardCharsets.UTF_8);
            return Change.ADDED;
        }
        if (present == null) {
            return Change.NONE;
        }
        Files.delete(meta);
        try (var rest = Files.list(pack)) {
            if (rest.findAny().isPresent()) {
                return Change.REMOVED;
            }
        }
        Files.delete(pack);
        return Change.REMOVED;
    }
}
