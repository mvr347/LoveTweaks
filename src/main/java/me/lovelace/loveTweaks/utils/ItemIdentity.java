package me.lovelace.loveTweaks.utils;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Fallback recognition of a custom item by its text. The display name alone is not enough: an anvil renames any paper to
 * the scroll's name, so the lore the server configured must match as well (an anvil cannot write lore).
 */
public final class ItemIdentity {
    private ItemIdentity() {}

    public static boolean sameText(Component name, List<? extends Component> lore, String expectedName, List<String> expectedLore) {
        if (name == null || expectedName == null || expectedLore == null || expectedLore.isEmpty() || lore == null) {
            return false;
        }
        var plain = PlainTextComponentSerializer.plainText();
        String want = GuiItemUtil.stripColor(expectedName);
        if (want.isEmpty() || !want.equalsIgnoreCase(GuiItemUtil.stripColor(plain.serialize(name)))) return false;
        var wantLore = expectedLore.stream().map(GuiItemUtil::stripColor).filter(s -> !s.isBlank()).toList();
        var haveLore = lore.stream().map(c -> GuiItemUtil.stripColor(plain.serialize(c))).filter(s -> !s.isBlank()).toList();
        return !wantLore.isEmpty() && wantLore.equals(haveLore);
    }
}
