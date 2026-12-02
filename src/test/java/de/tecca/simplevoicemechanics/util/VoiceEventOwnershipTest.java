package de.tecca.simplevoicemechanics.util;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoiceEventOwnershipTest {

    @Test
    void requiresBothSpeakerAndEventPositionToBelongToCurrentRegion() {
        Player player = proxy(Player.class);
        World world = proxy(World.class);
        Location location = new Location(world, 4, 70, 9);
        AtomicInteger locationChecks = new AtomicInteger();

        assertFalse(VoiceEventOwnership.isSupported(null, location, ignored -> true, ignored -> true));
        assertFalse(VoiceEventOwnership.isSupported(player, new Location(null, 4, 70, 9),
                ignored -> true, ignored -> true));
        assertFalse(VoiceEventOwnership.isSupported(player, location, ignored -> false, ignored -> {
            locationChecks.incrementAndGet();
            return true;
        }));
        assertEquals(0, locationChecks.get());

        assertFalse(VoiceEventOwnership.isSupported(player, location, ignored -> true, ignored -> false));
        assertTrue(VoiceEventOwnership.isSupported(player, location, ignored -> true, ignored -> true));
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[]{type},
                (instance, method, arguments) -> null
        );
    }
}
