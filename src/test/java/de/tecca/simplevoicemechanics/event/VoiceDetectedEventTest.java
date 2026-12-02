package de.tecca.simplevoicemechanics.event;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VoiceDetectedEventTest {

    @Test
    void eventKeepsAndReturnsAnIndependentLocationSnapshot() {
        Location source = new Location(null, 4.5, 70.0, -2.0);
        VoiceDetectedEvent event = new VoiceDetectedEvent(null, source, -32.0);

        source.setX(99.0);
        Location firstRead = event.getLocation();
        assertEquals(4.5, firstRead.getX(), 0.0001);

        firstRead.setZ(99.0);
        assertEquals(-2.0, event.getLocation().getZ(), 0.0001);
        assertEquals(-32.0, event.getDecibels(), 0.0001);
    }
}
