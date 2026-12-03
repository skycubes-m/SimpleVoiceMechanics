package de.tecca.simplevoicemechanics.manager;

import de.tecca.simplevoicemechanics.event.VoiceDetectedEvent;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigSnapshotTest {

    @Test
    void preloadsRangesDefaultsAndBlacklistsAndReturnsDetachedYaml() {
        YamlConfiguration source = config(false, 7.0);
        source.set("mob-hearing.hostile-mobs.blacklist", List.of("PHANTOM"));
        source.set("mob-hearing.neutral-mobs.blacklist", List.of("SPIDER"));
        source.set("mob-hearing.peaceful-mobs.blacklist", List.of("COW"));
        source.set("mob-hearing.hostile-mobs.group-alert.ranges.default", 19.0);
        source.set("mob-hearing.hostile-mobs.group-alert.ranges.zombie", 31.0);

        ConfigManager.ConfigSnapshot snapshot = ConfigManager.snapshotFrom(source);
        source.set("mob-hearing.hostile-mobs.enabled", true);
        source.set("mob-hearing.hostile-mobs.blacklist", List.of("SKELETON"));
        source.set("mob-hearing.neutral-mobs.blacklist", List.of("COW"));
        source.set("mob-hearing.peaceful-mobs.blacklist", List.of("SPIDER"));
        source.set("mob-hearing.hostile-mobs.group-alert.ranges.default", 99.0);
        source.set("mob-hearing.hostile-mobs.group-alert.ranges.zombie", 99.0);

        assertFalse(snapshot.isHostileMobsEnabled());
        assertTrue(snapshot.isHostileBlacklisted(EntityType.PHANTOM));
        assertFalse(snapshot.isHostileBlacklisted(EntityType.SKELETON));
        assertTrue(snapshot.isNeutralBlacklisted(EntityType.SPIDER));
        assertFalse(snapshot.isNeutralBlacklisted(EntityType.COW));
        assertTrue(snapshot.isPeacefulBlacklisted(EntityType.COW));
        assertFalse(snapshot.isPeacefulBlacklisted(EntityType.SPIDER));
        assertEquals(31.0, snapshot.getGroupAlertRange("zombie"));
        assertEquals(19.0, snapshot.getGroupAlertRange("skeleton"));
        assertEquals(19.0, snapshot.getGroupAlertRange(null));

        FileConfiguration detached = snapshot.getConfig();
        detached.set("mob-hearing.hostile-mobs.enabled", true);
        detached.set("mob-hearing.hostile-mobs.group-alert.ranges.zombie", 8.0);
        assertFalse(snapshot.isHostileMobsEnabled());
        assertEquals(31.0, snapshot.getGroupAlertRange("zombie"));
    }

    @Test
    void externallyEmittedVoiceEventCapturesOneConfigGenerationForAllListeners() {
        ConfigManager.ConfigSnapshot firstGeneration = ConfigManager.snapshotFrom(config(false, 7.0));
        ConfigManager.ConfigSnapshot secondGeneration = ConfigManager.snapshotFrom(config(true, 31.0));
        VoiceDetectedEvent event = new VoiceDetectedEvent(null, null, -24.0);

        ConfigManager.ConfigSnapshot captured = event.captureConfigSnapshot(firstGeneration);

        assertTrue(captured == firstGeneration);
        assertTrue(event.captureConfigSnapshot(secondGeneration) == firstGeneration);
        assertFalse(event.captureConfigSnapshot(secondGeneration).isHostileMobsEnabled());
        assertEquals(7.0, event.captureConfigSnapshot(secondGeneration).getGroupAlertRange("zombie"), 0.0001);
    }

    @Test
    void concurrentToggleAndReloadPublicationKeepsEachSnapshotConsistent() throws Exception {
        YamlConfiguration source = config(false, 7.0);
        ConfigUpdateCoordinator coordinator = new ConfigUpdateCoordinator();
        ConfigManager.SnapshotReference published = new ConfigManager.SnapshotReference();
        ConfigManager.ConfigSnapshot original = ConfigManager.snapshotFrom(source);
        published.publish(original);

        int toggleCount = 400;
        int reloadCount = 400;
        int workerCount = 8;
        ExecutorService workers = Executors.newFixedThreadPool(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean finished = new AtomicBoolean();
        AtomicReference<Throwable> readerFailure = new AtomicReference<>();
        List<Future<?>> operations = new ArrayList<>();

        Future<?> reader = workers.submit(() -> {
            try {
                start.await();
                while (!finished.get()) {
                    assertConsistent(published.get());
                }
            } catch (Throwable throwable) {
                readerFailure.set(throwable);
            }
        });

        for (int i = 0; i < toggleCount; i++) {
            operations.add(workers.submit(() -> {
                await(start);
                coordinator.runSerialized(() -> {
                    boolean enabled = !source.getBoolean("mob-hearing.hostile-mobs.enabled");
                    source.set("mob-hearing.hostile-mobs.enabled", enabled);
                    source.set("mob-hearing.hostile-mobs.group-alert.ranges.zombie", enabled ? 31.0 : 7.0);
                    published.publish(ConfigManager.snapshotFrom(source));
                });
            }));
        }
        for (int i = 0; i < reloadCount; i++) {
            operations.add(workers.submit(() -> {
                await(start);
                coordinator.runSerialized(() -> published.publish(ConfigManager.snapshotFrom(source)));
            }));
        }

        try {
            start.countDown();
            for (Future<?> operation : operations) {
                operation.get();
            }
            finished.set(true);
            reader.get();
        } finally {
            finished.set(true);
            workers.shutdownNow();
        }

        assertNull(readerFailure.get());
        assertConsistent(published.get());
        assertFalse(source.getBoolean("mob-hearing.hostile-mobs.enabled"));
        assertFalse(original.isHostileMobsEnabled());
        assertEquals(7.0, original.getGroupAlertRange("zombie"));
    }

    private static void assertConsistent(ConfigManager.ConfigSnapshot snapshot) {
        assertNotNull(snapshot);
        assertEquals(snapshot.isHostileMobsEnabled() ? 31.0 : 7.0,
                snapshot.getGroupAlertRange("zombie"), 0.0001);
    }

    private static YamlConfiguration config(boolean hostileEnabled, double zombieRange) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("detection.max-range", 16.0);
        config.set("detection.min-range", 2.0);
        config.set("detection.falloff-curve", 1.0);
        config.set("mob-hearing.enabled", true);
        config.set("mob-hearing.hostile-mobs.enabled", hostileEnabled);
        config.set("mob-hearing.hostile-mobs.group-alert.ranges.zombie", zombieRange);
        config.set("sculk-hearing.enabled", true);
        config.set("environmental-modifiers.enabled", true);
        return config;
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for concurrent config operation", exception);
        }
    }
}
