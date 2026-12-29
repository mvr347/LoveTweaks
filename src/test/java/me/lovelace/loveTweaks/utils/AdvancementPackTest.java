package me.lovelace.loveTweaks.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvancementPackTest {

    @TempDir
    Path level;

    @Test
    void writesOnceAndRemovesWhenTurnedOn() throws IOException {
        Path pack = level.resolve("datapacks").resolve(AdvancementPack.FOLDER);

        assertEquals(AdvancementPack.Change.ADDED, AdvancementPack.sync(level, true));
        assertTrue(Files.readString(pack.resolve("pack.mcmeta")).contains("advancement/.*"));
        assertEquals(AdvancementPack.Change.NONE, AdvancementPack.sync(level, true));

        assertEquals(AdvancementPack.Change.REMOVED, AdvancementPack.sync(level, false));
        assertFalse(Files.exists(pack));
        assertEquals(AdvancementPack.Change.NONE, AdvancementPack.sync(level, false));
    }

    @Test
    void leavesAPackItDidNotWrite() throws IOException {
        Path meta = Files.createDirectories(level.resolve("datapacks").resolve(AdvancementPack.FOLDER))
                .resolve("pack.mcmeta");
        String foreign = "{\"pack\": {\"description\": \"Backup of LoveTweaks: vanilla advancements are off\"}}";
        Files.writeString(meta, foreign);

        assertEquals(AdvancementPack.Change.FOREIGN, AdvancementPack.sync(level, true));
        assertEquals(AdvancementPack.Change.FOREIGN, AdvancementPack.sync(level, false));
        assertEquals(foreign, Files.readString(meta));
    }

    @Test
    void findsTheFolderWithLevelDat() throws IOException {
        Path dimension = Files.createDirectories(level.resolve("dimensions/minecraft/overworld"));
        assertNull(AdvancementPack.levelFolder(dimension));

        Files.createFile(level.resolve("level.dat"));
        assertEquals(level.toAbsolutePath(), AdvancementPack.levelFolder(dimension));
        assertEquals(level.toAbsolutePath(), AdvancementPack.levelFolder(level));
    }
}
