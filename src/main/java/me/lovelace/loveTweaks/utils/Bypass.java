package me.lovelace.loveTweaks.utils;

import org.bukkit.entity.Player;

/**
 * Admin bypass ({@code /lea bypass}) as seen through LoveCore. It lifts cooldowns, cast times and prices only; safety limits
 * (world, height, border, distance) are never asked of it. Without LoveCore or LoveEssential the answer is always false,
 * so a missing plugin never removes a restriction.
 */
public final class Bypass {
    private Bypass() {}

    public static boolean active(Player player) {
        try {
            return dev.lovelace.lovecore.api.LoveCore.bypassing(player);
        } catch (LinkageError coreMissingOrOld) {
            return false;
        }
    }
}
