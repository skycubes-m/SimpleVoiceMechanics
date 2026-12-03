package de.tecca.simplevoicemechanics.manager;

import org.bukkit.configuration.file.YamlConfiguration;

/** Test-only snapshots shared by the production-listener dispatch fixtures. */
public final class VoiceListenerConfigSnapshots {

    private VoiceListenerConfigSnapshots() {
    }

    public static ConfigManager.ConfigSnapshot create(boolean mobReactionsEnabled, boolean sculkEnabled) {
        return create(mobReactionsEnabled, sculkEnabled, false);
    }

    public static ConfigManager.ConfigSnapshot createInvisibleGroupAlert() {
        return create(true, false, true);
    }

    private static ConfigManager.ConfigSnapshot create(boolean mobReactionsEnabled, boolean sculkEnabled,
                                                       boolean invisibleGroupAlert) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("detection.max-range", 8.0);
        config.set("detection.min-range", 0.0);
        config.set("detection.falloff-curve", 1.0);
        config.set("mob-hearing.enabled", true);
        config.set("mob-hearing.hostile-mobs.enabled", mobReactionsEnabled);
        config.set("mob-hearing.hostile-mobs.volume-threshold-db", -127.0);
        config.set("mob-hearing.hostile-mobs.max-range", invisibleGroupAlert ? 2.0 : 8.0);
        config.set("mob-hearing.hostile-mobs.min-range", 0.0);
        config.set("mob-hearing.hostile-mobs.falloff-curve", 1.0);
        config.set("mob-hearing.hostile-mobs.invisible-players.enabled", invisibleGroupAlert);
        config.set("mob-hearing.hostile-mobs.group-alert.enabled", invisibleGroupAlert);
        config.set("mob-hearing.hostile-mobs.group-alert.max-alerts", 5);
        config.set("mob-hearing.hostile-mobs.group-alert.ranges.default", 10.0);
        config.set("mob-hearing.neutral-mobs.enabled", mobReactionsEnabled && !invisibleGroupAlert);
        config.set("mob-hearing.neutral-mobs.volume-threshold-db", -127.0);
        config.set("mob-hearing.neutral-mobs.max-range", 8.0);
        config.set("mob-hearing.neutral-mobs.min-range", 0.0);
        config.set("mob-hearing.neutral-mobs.falloff-curve", 1.0);
        config.set("mob-hearing.neutral-mobs.natural-behavior.reaction-chance", 1.0);
        config.set("mob-hearing.peaceful-mobs.enabled", false);
        config.set("mob-hearing.warden.enabled", false);
        config.set("sculk-hearing.enabled", sculkEnabled);
        config.set("sculk-hearing.volume-threshold-db", -127.0);
        config.set("sculk-hearing.max-range", 4.0);
        config.set("sculk-hearing.min-range", 0.0);
        config.set("sculk-hearing.falloff-curve", 1.0);
        config.set("sculk-hearing.max-scan-radius", 4);
        config.set("sculk-hearing.visuals.vibration-particle", false);
        config.set("environmental-modifiers.enabled", false);
        config.set("environmental-modifiers.biome-modifiers.enabled", false);
        config.set("environmental-modifiers.time-modifiers.enabled", false);
        return ConfigManager.snapshotFrom(config);
    }
}
