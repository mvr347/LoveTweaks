package me.lovelace.loveTweaks.herald;

import me.lovelace.loveTweaks.utils.NpcTax;
import dev.lovelace.lovecore.api.LoveCore;
import dev.lovelace.lovecore.api.economy.LoveEconomy;
import me.lovelace.loveTweaks.LoveTweaks;
import me.lovelace.loveTweaks.integration.ChatFilterIntegration;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Holds the Herald's independent announcement slots (see {@link HeraldSlot}), the pricing
 * formula, the purchase flow (profanity check, then funds), persistence, and the once-a-minute
 * round-robin broadcast rotation.
 */
public class HeraldManager {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    public enum PurchaseResult {
        SUCCESS, SLOT_TAKEN, SLOT_LOCKED, EMPTY_MESSAGE, TOO_LONG, INSUFFICIENT_FUNDS, REJECTED_PROFANITY, ALREADY_OWNS_SLOT
    }

    /** Why a free slot cannot be bought by a given player right now (drives the inactive-button look). */
    public enum Unavailability {
        NONE, SLOT_LOCKED, OWNS_SLOT, NO_ECONOMY, NO_FUNDS
    }

    /**
     * Slots open strictly in order: slot {@code index} can be bought only while it is free and either
     * is the first slot or the slot right before it is occupied. Pure function so the GUI and
     * {@link #purchase} share one rule.
     */
    public static boolean isSlotUnlocked(List<HeraldSlot> slots, int index) {
        if (index < 0 || index >= slots.size()) {
            return false;
        }
        if (slots.get(index).isActive()) {
            return false;
        }
        return index == 0 || slots.get(index - 1).isActive();
    }

    /** Picks the single reason to show, by priority: locked, already owns a slot, no economy, no funds. */
    public static Unavailability resolveUnavailability(boolean unlocked, boolean ownsSlot,
                                                       boolean economyPresent, boolean canAffordMinimum) {
        if (!unlocked) return Unavailability.SLOT_LOCKED;
        if (ownsSlot) return Unavailability.OWNS_SLOT;
        if (!economyPresent) return Unavailability.NO_ECONOMY;
        if (!canAffordMinimum) return Unavailability.NO_FUNDS;
        return Unavailability.NONE;
    }

    /** Reason why the free slot {@code slotIndex} is unavailable to {@code player}, or {@link Unavailability#NONE}. */
    public synchronized Unavailability unavailability(Player player, int slotIndex) {
        var economy = LoveCore.service(LoveEconomy.class);
        boolean canAfford = economy.isPresent()
                && economy.get().has(player, plugin.getLoveTweaksConfig().getHeraldMinCost());
        return resolveUnavailability(isSlotUnlocked(slots, slotIndex),
                playerOwnsAnySlot(player.getUniqueId()), economy.isPresent(), canAfford);
    }

    private final LoveTweaks plugin;
    private final ChatFilterIntegration chatFilter;
    private final File dataFile;

    private final List<HeraldSlot> slots = new ArrayList<>();
    private int rotatorIndex;

    public HeraldManager(LoveTweaks plugin, ChatFilterIntegration chatFilter) {
        this.plugin = plugin;
        this.chatFilter = chatFilter;
        this.dataFile = new File(plugin.getDataFolder(), "herald-data.yml");
        resize(plugin.getLoveTweaksConfig().getHeraldSlots());
        load();
    }

    /** Keeps the slot list in sync with a (re)loaded {@code herald.slots} count. */
    public void resize(int newSize) {
        newSize = Math.max(1, newSize);
        while (slots.size() < newSize) slots.add(new HeraldSlot());
        while (slots.size() > newSize) slots.remove(slots.size() - 1);
        if (rotatorIndex >= slots.size()) rotatorIndex = 0;
    }

    public int slotCount() {
        return slots.size();
    }

    public HeraldSlot getSlot(int index) {
        return slots.get(index);
    }

    public long computeCost(int durationMinutes, int messageLength) {
        var cfg = plugin.getLoveTweaksConfig();
        int minDuration = cfg.getHeraldMinDurationMinutes();
        int maxDuration = cfg.getHeraldMaxDurationMinutes();
        int maxLength = cfg.getHeraldMaxMessageLength();
        long minCost = cfg.getHeraldMinCost();
        long maxCost = cfg.getHeraldMaxCost();

        double durationFactor = maxDuration > minDuration
                ? clamp01((durationMinutes - minDuration) / (double) (maxDuration - minDuration))
                : 1.0;
        double lengthFactor = maxLength > 0 ? clamp01(messageLength / (double) maxLength) : 0.0;
        double blend = (durationFactor + lengthFactor) / 2.0;

        long cost = minCost + Math.round((maxCost - minCost) * blend);
        return Math.max(minCost, Math.min(maxCost, cost));
    }

    /** What this player pays for the slot, reputation tax included. */
    public long computeCost(UUID playerId, int durationMinutes, int messageLength) {
        return NpcTax.apply(playerId, computeCost(durationMinutes, messageLength));
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    /**
     * Attempts to purchase {@code slotIndex} for {@code player}. The profanity check runs before
     * money changes hands: a rejected message costs the player nothing, so LoveChatFilter (when
     * present) is checked first and only a message that passes gets to the funds check and charge.
     */
    public synchronized PurchaseResult purchase(Player player, int slotIndex, int durationMinutes, String rawMessage) {
        if (slotIndex < 0 || slotIndex >= slots.size()) {
            return PurchaseResult.SLOT_TAKEN;
        }
        HeraldSlot slot = slots.get(slotIndex);
        if (slot.isActive()) {
            return PurchaseResult.SLOT_TAKEN;
        }
        // Slots open sequentially. Checked server-side before any money moves, so a click race or a
        // stale GUI cannot buy slot N+1 while slot N is still free.
        if (!isSlotUnlocked(slots, slotIndex)) {
            return PurchaseResult.SLOT_LOCKED;
        }
        // 2026-09-26: один игрок мог выкупить все 3 слота глашатая сразу - проверялась только
        // занятость КОНКРЕТНОГО слота, но не то, что этот же player.getUniqueId() уже владеет
        // другим активным слотом. Лимит - один активный слот на игрока одновременно.
        if (playerOwnsAnySlot(player.getUniqueId())) {
            return PurchaseResult.ALREADY_OWNS_SLOT;
        }

        String message = rawMessage == null ? "" : rawMessage.trim();
        if (message.isEmpty()) {
            return PurchaseResult.EMPTY_MESSAGE;
        }
        int maxLength = plugin.getLoveTweaksConfig().getHeraldMaxMessageLength();
        if (message.length() > maxLength) {
            return PurchaseResult.TOO_LONG;
        }

        if (chatFilter.isProfane(message)) {
            return PurchaseResult.REJECTED_PROFANITY;
        }

        // /lea bypass lifts the price only; the slot order, the one-slot limit and the profanity check above still apply.
        if (!me.lovelace.loveTweaks.utils.Bypass.active(player)) {
            long cost = computeCost(player.getUniqueId(), durationMinutes, message.length());
            var economy = LoveCore.service(LoveEconomy.class);
            if (economy.isEmpty() || !economy.get().has(player, cost)) {
                return PurchaseResult.INSUFFICIENT_FUNDS;
            }
            // charge() is the authority; has() above is only a pre-check.
            if (!economy.get().charge(player, cost)) {
                return PurchaseResult.INSUFFICIENT_FUNDS;
            }
        }

        long durationMillis = TimeUnit.MINUTES.toMillis(durationMinutes);
        slot.activate(player.getUniqueId(), player.getName(), message, durationMillis);
        save();
        return PurchaseResult.SUCCESS;
    }

    /** True if {@code playerId} already owns an active slot (see the one-slot-per-player limit in {@link #purchase}). */
    public synchronized boolean playerOwnsAnySlot(UUID playerId) {
        for (HeraldSlot other : slots) {
            if (other.isActive() && playerId.equals(other.ownerId())) {
                return true;
            }
        }
        return false;
    }

    public synchronized void clear() {
        for (HeraldSlot slot : slots) slot.clear();
        save();
    }

    /** Advances the rotation by exactly one slot and broadcasts it if it's active. Called once a minute. */
    public synchronized void tickBroadcast() {
        if (slots.isEmpty()) return;

        HeraldSlot slot = slots.get(rotatorIndex);
        rotatorIndex = (rotatorIndex + 1) % slots.size();

        if (slot.isActive()) {
            broadcast(slot);
        } else if (slot.ownerId() != null) {
            slot.clear();
            save();
        }
    }

    /**
     * Server-declared hunt announcement, called via reflection from LoveBehavior's
     * LoveHuntBridge shortly after a Terrible-politeness player (with an active LoveHunt
     * auto-bounty) logs in. Independent of the purchasable slots above - not tied to any slot,
     * not persisted, just a one-off broadcast using its own {@code herald.gui.hunt-announcement-format}.
     */
    public void announceHuntedPlayer(String targetName) {
        String template = plugin.getLoveTweaksConfig().getHeraldGuiConfig().message("hunt-announcement-format");
        String text = template.replace("<player>", targetName == null ? "" : targetName);
        plugin.getServer().broadcast(colorize(withPrefix(text)));
    }

    /**
     * Daily contract rotation announcement, called via reflection from LoveContracts
     * (HeraldBridge) after each rotation. Like {@link #announceHuntedPlayer} it is not tied to a
     * purchasable slot and not persisted. Must be called on the main thread.
     */
    public void announceContractsRotation() {
        String text = plugin.getLoveTweaksConfig().getHeraldGuiConfig().message("contracts-rotation-format");
        if (text == null || text.isBlank()) {
            return;
        }
        plugin.getServer().broadcast(colorize(withPrefix(text)));
    }

    /**
     * Announcement from another plugin (LoveShop caravans/wanderer), called via reflection from its
     * HeraldBridge. The body is already a component; the herald prefix is put in front of it so every
     * announcement on the server looks the same. Must be called on the main thread.
     */
    public void announce(Component body) {
        if (body == null) {
            return;
        }
        plugin.getServer().broadcast(colorize(prefix()).append(body));
    }

    private String prefix() {
        return plugin.getLoveTweaksConfig().getHeraldGuiConfig().message("prefix");
    }

    /** Substitutes the shared {@code <prefix>} token; a template without it (old config) is left as is. */
    private String withPrefix(String template) {
        return template.replace("<prefix>", prefix());
    }

    private void broadcast(HeraldSlot slot) {
        String template = plugin.getLoveTweaksConfig().getHeraldGuiConfig().message("broadcast-format");
        String text = template
                .replace("<buyer>", slot.ownerName() == null ? "" : slot.ownerName())
                .replace("<message>", slot.message() == null ? "" : slot.message());
        plugin.getServer().broadcast(colorize(withPrefix(text)));
    }

    private static Component colorize(String text) {
        return LEGACY.deserialize(text.replace('&', '§'));
    }

    private synchronized void load() {
        if (!dataFile.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection slotsSection = yaml.getConfigurationSection("slots");
        if (slotsSection == null) return;

        for (String key : slotsSection.getKeys(false)) {
            int index;
            try {
                index = Integer.parseInt(key);
            } catch (NumberFormatException exception) {
                continue;
            }
            if (index < 0 || index >= slots.size()) continue;

            ConfigurationSection s = slotsSection.getConfigurationSection(key);
            if (s == null) continue;

            String ownerIdRaw = s.getString("owner-id");
            String ownerName = s.getString("owner-name");
            String message = s.getString("message");
            long expiresAt = s.getLong("expires-at", 0);
            if (ownerIdRaw == null || message == null || expiresAt <= System.currentTimeMillis()) {
                continue;
            }
            try {
                UUID ownerId = UUID.fromString(ownerIdRaw);
                HeraldSlot slot = slots.get(index);
                slot.activate(ownerId, ownerName, message, expiresAt - System.currentTimeMillis());
            } catch (IllegalArgumentException exception) {
                // corrupt entry — skip
            }
        }
    }

    private synchronized void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (int i = 0; i < slots.size(); i++) {
            HeraldSlot slot = slots.get(i);
            if (!slot.isActive()) continue;
            String path = "slots." + i;
            yaml.set(path + ".owner-id", slot.ownerId().toString());
            yaml.set(path + ".owner-name", slot.ownerName());
            yaml.set(path + ".message", slot.message());
            yaml.set(path + ".expires-at", slot.expiresAt());
        }
        try {
            if (dataFile.getParentFile() != null) {
                dataFile.getParentFile().mkdirs();
            }
            yaml.save(dataFile);
        } catch (IOException exception) {
            plugin.getLogger().warning("Не удалось сохранить herald-data.yml: " + exception.getMessage());
        }
    }
}
