package me.lovelace.loveTweaks.repair;

import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/** Texts of the craftsman menus from {@code blacksmith.gui.*} (new keys, so old server configs get the defaults). */
final class GuiText {
    private final JavaPlugin plugin;

    GuiText(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    String text(String key, String... replacements) {
        String value = plugin.getConfig().getString("blacksmith.gui." + key, key);
        for (int i = 0; i + 1 < replacements.length; i += 2) value = value.replace(replacements[i], replacements[i + 1]);
        return value;
    }

    List<String> lore(String key, String... replacements) {
        List<String> raw = plugin.getConfig().getStringList("blacksmith.gui." + key);
        List<String> out = new ArrayList<>();
        for (String line : raw) {
            for (int i = 0; i + 1 < replacements.length; i += 2) line = line.replace(replacements[i], replacements[i + 1]);
            out.add(line);
        }
        return out;
    }
}
