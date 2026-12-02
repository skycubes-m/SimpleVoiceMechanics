package de.tecca.simplevoicemechanics.util;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Ownership gate for synchronously processed voice events. Externally emitted events are only
 * supported when both the speaker and the event position belong to the current region.
 */
public final class VoiceEventOwnership {

    private VoiceEventOwnership() {
    }

    public static boolean isSupported(Player player, Location eventLocation,
                                      Predicate<Player> ownsPlayer,
                                      Predicate<Location> ownsLocation) {
        Objects.requireNonNull(ownsPlayer, "ownsPlayer");
        Objects.requireNonNull(ownsLocation, "ownsLocation");
        if (player == null || eventLocation == null || eventLocation.getWorld() == null) {
            return false;
        }
        return ownsPlayer.test(player) && ownsLocation.test(eventLocation);
    }
}
