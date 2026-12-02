package de.tecca.simplevoicemechanics.util;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MobGroupAlertTest {

    @Test
    void skipsCandidateInvalidatedByEarlierReactionAndContinuesToLaterMob() {
        Set<String> validCandidates = new HashSet<>(Set.of("first", "queued", "later"));
        List<String> reacted = new ArrayList<>();

        int count = MobGroupAlert.processCandidates(
                List.of("first", "queued", "later"),
                5,
                () -> true,
                validCandidates::contains,
                ignored -> true,
                candidate -> {
                    reacted.add(candidate);
                    if (candidate.equals("first")) {
                        validCandidates.remove("queued");
                    }
                }
        );

        assertEquals(2, count);
        assertEquals(List.of("first", "later"), reacted);
    }

    @Test
    void stopsAfterOriginTargetPairLosesValidity() {
        AtomicBoolean pairValid = new AtomicBoolean(true);
        AtomicInteger candidateValidationCalls = new AtomicInteger();
        List<String> reacted = new ArrayList<>();

        int count = MobGroupAlert.processCandidates(
                List.of("first", "later"),
                5,
                pairValid::get,
                candidate -> {
                    candidateValidationCalls.incrementAndGet();
                    return true;
                },
                ignored -> true,
                candidate -> {
                    reacted.add(candidate);
                    pairValid.set(false);
                }
        );

        assertEquals(1, count);
        assertEquals(List.of("first"), reacted);
        assertEquals(2, candidateValidationCalls.get());
    }
}
