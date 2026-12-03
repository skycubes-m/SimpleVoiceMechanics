package de.tecca.simplevoicemechanics.event;

import de.tecca.simplevoicemechanics.manager.ConfigManager;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.Objects;

/**
 * Event fired when a player's voice is detected above the configured threshold.
 *
 * <p>This event provides:
 * <ul>
 *   <li>The speaking player</li>
 *   <li>The location where voice was detected</li>
 *   <li>The audio level in decibels</li>
 * </ul>
 *
 * <p>On Folia, this event must be emitted on the owning region of both the speaker and its
 * location. Mechanics listeners reject events emitted from an unsupported ownership context.
 *
 * <p>Audio level is measured in decibels (dB) from -127 (silence) to 0 (maximum).
 * Typical values:
 * <ul>
 *   <li>-100 to -80 dB: Very quiet</li>
 *   <li>-60 to -40 dB: Quiet speaking</li>
 *   <li>-40 to -20 dB: Normal speaking</li>
 *   <li>-20 to 0 dB: Loud speaking/shouting</li>
 * </ul>
 *
 * @author Tecca
 * @version 1.2.0
 */
public class VoiceDetectedEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Location location;
    private final double decibels;
    private volatile ConfigManager.ConfigSnapshot configSnapshot;
    private boolean cancelled;

    /**
     * Constructs a new VoiceDetectedEvent.
     *
     * @param player the player who spoke
     * @param location the location where voice was detected
     * @param decibels the audio level in decibels (-127 to 0)
     */
    public VoiceDetectedEvent(Player player, Location location, double decibels) {
        this(player, location, decibels, null);
    }

    /**
     * Constructs an event with the configuration snapshot captured for its voice-processing pass.
     *
     * @param player the speaking player
     * @param location the location where voice was detected
     * @param decibels the audio level in decibels (-127 to 0)
     * @param configSnapshot the immutable settings snapshot for this event, or {@code null} for
     *                       externally constructed events
     */
    public VoiceDetectedEvent(Player player, Location location, double decibels,
                              ConfigManager.ConfigSnapshot configSnapshot) {
        this.player = player;
        this.location = location == null ? null : location.clone();
        this.decibels = decibels;
        this.configSnapshot = configSnapshot;
    }

    /**
     * Gets the player who spoke.
     *
     * @return the speaking player
     */
    public Player getPlayer() {
        return player;
    }

    /**
     * Gets the location where voice was detected.
     *
     * @return the voice location
     */
    public Location getLocation() {
        return location == null ? null : location.clone();
    }

    /**
     * Returns the snapshot attached by the voice handler, or captures one once for an externally
     * constructed event. All mechanics listeners for this event therefore observe one generation.
     */
    public ConfigManager.ConfigSnapshot captureConfigSnapshot(ConfigManager configManager) {
        ConfigManager.ConfigSnapshot captured = configSnapshot;
        if (captured != null) {
            return captured;
        }
        Objects.requireNonNull(configManager, "configManager");
        synchronized (this) {
            if (configSnapshot == null) {
                configSnapshot = configManager.snapshot();
            }
            return configSnapshot;
        }
    }

    /**
     * Gets the audio level in decibels.
     *
     * <p>Range: -127 dB (silence) to 0 dB (maximum volume)
     *
     * @return the audio level in decibels
     */
    public double getDecibels() {
        return decibels;
    }

    /**
     * Gets the normalized volume (0.0 - 1.0).
     *
     * <p>Convenience method that converts decibels to a normalized value:
     * <ul>
     *   <li>-127 dB → 0.0</li>
     *   <li>-63.5 dB → 0.5</li>
     *   <li>0 dB → 1.0</li>
     * </ul>
     *
     * @return normalized volume between 0.0 and 1.0
     */
    public double getNormalizedVolume() {
        return (decibels + 127.0) / 127.0;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
