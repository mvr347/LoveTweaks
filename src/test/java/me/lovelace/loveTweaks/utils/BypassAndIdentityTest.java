package me.lovelace.loveTweaks.utils;

import static org.junit.jupiter.api.Assertions.*;

import dev.lovelace.lovecore.api.bypass.BypassService;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class BypassAndIdentityTest {
    ServerMock server;

    @BeforeEach
    void up() {
        server = MockBukkit.mock();
    }

    @AfterEach
    void down() {
        MockBukkit.unmock();
    }

    @Test
    void withoutTheServiceNobodyBypasses() {
        PlayerMock p = server.addPlayer();
        assertFalse(Bypass.active(p));
    }

    @Test
    void theServiceDecidesPerPlayer() {
        PlayerMock admin = server.addPlayer("admin");
        PlayerMock other = server.addPlayer("other");
        var plugin = MockBukkit.createMockPlugin();
        BypassService fake = p -> p.getName().equals("admin");
        server.getServicesManager().register(BypassService.class, fake, plugin, ServicePriority.Normal);
        assertTrue(Bypass.active(admin));
        assertFalse(Bypass.active(other));
    }

    @Test
    void aRenamedPlainItemIsNotAScrollButTheRealTextIs() {
        var lore = List.of("&7Строка один", "&7Строка два");
        List<Component> realLore = List.of(Component.text("Строка один"), Component.text("Строка два"));
        assertTrue(ItemIdentity.sameText(Component.text("Свиток"), realLore, "&6Свиток", lore));
        // An anvil rename: right name, no lore.
        assertFalse(ItemIdentity.sameText(Component.text("Свиток"), null, "&6Свиток", lore));
        assertFalse(ItemIdentity.sameText(Component.text("Свиток"), List.of(), "&6Свиток", lore));
        assertFalse(ItemIdentity.sameText(Component.text("Другое"), realLore, "&6Свиток", lore));
        // Nothing to compare against: never a match.
        assertFalse(ItemIdentity.sameText(Component.text("Свиток"), realLore, "&6Свиток", List.of()));
    }
}
