package de.tecca.simplevoicemechanics.manager;

import de.tecca.simplevoicemechanics.SimpleVoiceMechanics;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;

import java.util.HashSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Loads and exposes immutable configuration snapshots with a range-based detection system.
 *
 * <p>Handles:
 * <ul>
 *   <li>Global detection settings (max-range, min-range, falloff-curve)</li>
 *   <li>Per-category overrides (hostile, neutral, peaceful, warden, sculk)</li>
 *   <li>Per-category volume thresholds in decibels</li>
 *   <li>Mob blacklists</li>
 *   <li>Peaceful mob behaviors (look-at, follow-when-sneaking)</li>
 *   <li>Environmental modifiers (biome and time)</li>
 * </ul>
 *
 * @author Tecca
 * @version 1.3.0
 */
public class ConfigManager {

    // Configuration paths
    private static final String PATH_DETECTION = "detection";
    private static final String PATH_MOB_HEARING = "mob-hearing";
    private static final String PATH_SCULK = "sculk-hearing";
    private static final String PATH_ENVIRONMENTAL = "environmental-modifiers";

    private final SimpleVoiceMechanics plugin;
    private FileConfiguration config;
    private String serializedConfig;
    private final boolean frozenSnapshot;
    private boolean loaded;

    // Global detection settings
    private double defaultMaxRange;
    private double defaultMinRange;
    private double defaultFalloffCurve;

    // Mob hearing settings
    private boolean mobHearingEnabled;

    // Hostile mobs
    private boolean hostileMobsEnabled;
    private Double hostileMaxRange;
    private Double hostileMinRange;
    private Double hostileFalloffCurve;
    private double hostileVolumeThresholdDb;
    private Set<EntityType> hostileBlacklist;
    private boolean invisiblePlayerInvestigationEnabled;
    private double invisiblePlayerMovementTolerance;
    private int invisiblePlayerInvestigationTimeout;
    private boolean invisiblePlayerAttackIfStillThere;

    // Neutral mobs
    private boolean neutralMobsEnabled;
    private boolean neutralLookAtPlayer;
    private Double neutralMaxRange;
    private Double neutralMinRange;
    private Double neutralFalloffCurve;
    private double neutralVolumeThresholdDb;
    private double neutralReactionChance;
    private int neutralLookDuration;
    private int neutralReactionCooldown;
    private Set<EntityType> neutralBlacklist;

    // Peaceful mobs
    private boolean peacefulMobsEnabled;
    private boolean peacefulLookAtPlayer;
    private Double peacefulMaxRange;
    private Double peacefulMinRange;
    private Double peacefulFalloffCurve;
    private double peacefulVolumeThresholdDb;
    private double peacefulReactionChance;
    private int peacefulLookDuration;
    private int peacefulReactionCooldown;
    private Set<EntityType> peacefulBlacklist;
    // Flee behavior
    private boolean fleeEnabled;
    private double fleeVolumeDb;
    private double fleeDistance;
    private int fleeDuration;
    // Follow behavior
    private boolean followWhenSneakingEnabled;
    private boolean requireEyeContact;
    private double eyeContactRange;
    private int eyeContactMemory;
    private int followDuration;
    private double followMaxDistance;

    // Warden
    private boolean wardenEnabled;
    private Double wardenMaxRange;
    private Double wardenMinRange;
    private Double wardenFalloffCurve;
    private double wardenVolumeThresholdDb;

    // Sculk sensors
    private boolean sculkEnabled;
    private Double sculkMaxRange;
    private Double sculkMinRange;
    private Double sculkFalloffCurve;
    private double sculkVolumeThresholdDb;
    private long sculkCooldown;
    private boolean sculkVibrationParticle;
    private int sculkVibrationMinArrivalTicks;
    private int sculkVibrationMaxArrivalTicks;

    // Environmental modifiers
    private boolean environmentalModifiersEnabled;
    private boolean biomeModifiersEnabled;
    private boolean timeModifiersEnabled;

    // Mob group alerts
    private boolean mobGroupAlertEnabled;
    private int maxMobAlerts;
    private double groupAlertRangeDefault = 16.0;
    private Map<String, Double> groupAlertRanges = new HashMap<>();

    // Sculk performance
    private int sculkMaxScanRadius;

    // Debug settings
    private boolean audioLoggingEnabled;
    private boolean rangeLoggingEnabled;
    private boolean detectionLoggingEnabled;
    private boolean wardenLoggingEnabled;
    private boolean sculkLoggingEnabled;
    private boolean peacefulLoggingEnabled;
    private boolean environmentalLoggingEnabled;
    private boolean groupAlertLoggingEnabled;

    public ConfigManager(SimpleVoiceMechanics plugin) {
        this.plugin = plugin;
        this.frozenSnapshot = false;
    }

    private ConfigManager(ConfigManager source) {
        this.plugin = source.plugin;
        this.frozenSnapshot = true;
        this.loaded = true;
        this.serializedConfig = source.serializedConfig;

        this.defaultMaxRange = source.defaultMaxRange;
        this.defaultMinRange = source.defaultMinRange;
        this.defaultFalloffCurve = source.defaultFalloffCurve;
        this.mobHearingEnabled = source.mobHearingEnabled;

        this.hostileMobsEnabled = source.hostileMobsEnabled;
        this.hostileMaxRange = source.hostileMaxRange;
        this.hostileMinRange = source.hostileMinRange;
        this.hostileFalloffCurve = source.hostileFalloffCurve;
        this.hostileVolumeThresholdDb = source.hostileVolumeThresholdDb;
        this.hostileBlacklist = immutableCopy(source.hostileBlacklist);
        this.invisiblePlayerInvestigationEnabled = source.invisiblePlayerInvestigationEnabled;
        this.invisiblePlayerMovementTolerance = source.invisiblePlayerMovementTolerance;
        this.invisiblePlayerInvestigationTimeout = source.invisiblePlayerInvestigationTimeout;
        this.invisiblePlayerAttackIfStillThere = source.invisiblePlayerAttackIfStillThere;

        this.neutralMobsEnabled = source.neutralMobsEnabled;
        this.neutralLookAtPlayer = source.neutralLookAtPlayer;
        this.neutralMaxRange = source.neutralMaxRange;
        this.neutralMinRange = source.neutralMinRange;
        this.neutralFalloffCurve = source.neutralFalloffCurve;
        this.neutralVolumeThresholdDb = source.neutralVolumeThresholdDb;
        this.neutralReactionChance = source.neutralReactionChance;
        this.neutralLookDuration = source.neutralLookDuration;
        this.neutralReactionCooldown = source.neutralReactionCooldown;
        this.neutralBlacklist = immutableCopy(source.neutralBlacklist);

        this.peacefulMobsEnabled = source.peacefulMobsEnabled;
        this.peacefulLookAtPlayer = source.peacefulLookAtPlayer;
        this.peacefulMaxRange = source.peacefulMaxRange;
        this.peacefulMinRange = source.peacefulMinRange;
        this.peacefulFalloffCurve = source.peacefulFalloffCurve;
        this.peacefulVolumeThresholdDb = source.peacefulVolumeThresholdDb;
        this.peacefulReactionChance = source.peacefulReactionChance;
        this.peacefulLookDuration = source.peacefulLookDuration;
        this.peacefulReactionCooldown = source.peacefulReactionCooldown;
        this.peacefulBlacklist = immutableCopy(source.peacefulBlacklist);
        this.fleeEnabled = source.fleeEnabled;
        this.fleeVolumeDb = source.fleeVolumeDb;
        this.fleeDistance = source.fleeDistance;
        this.fleeDuration = source.fleeDuration;
        this.followWhenSneakingEnabled = source.followWhenSneakingEnabled;
        this.requireEyeContact = source.requireEyeContact;
        this.eyeContactRange = source.eyeContactRange;
        this.eyeContactMemory = source.eyeContactMemory;
        this.followDuration = source.followDuration;
        this.followMaxDistance = source.followMaxDistance;

        this.wardenEnabled = source.wardenEnabled;
        this.wardenMaxRange = source.wardenMaxRange;
        this.wardenMinRange = source.wardenMinRange;
        this.wardenFalloffCurve = source.wardenFalloffCurve;
        this.wardenVolumeThresholdDb = source.wardenVolumeThresholdDb;

        this.sculkEnabled = source.sculkEnabled;
        this.sculkMaxRange = source.sculkMaxRange;
        this.sculkMinRange = source.sculkMinRange;
        this.sculkFalloffCurve = source.sculkFalloffCurve;
        this.sculkVolumeThresholdDb = source.sculkVolumeThresholdDb;
        this.sculkCooldown = source.sculkCooldown;
        this.sculkVibrationParticle = source.sculkVibrationParticle;
        this.sculkVibrationMinArrivalTicks = source.sculkVibrationMinArrivalTicks;
        this.sculkVibrationMaxArrivalTicks = source.sculkVibrationMaxArrivalTicks;
        this.sculkMaxScanRadius = source.sculkMaxScanRadius;

        this.environmentalModifiersEnabled = source.environmentalModifiersEnabled;
        this.biomeModifiersEnabled = source.biomeModifiersEnabled;
        this.timeModifiersEnabled = source.timeModifiersEnabled;
        this.mobGroupAlertEnabled = source.mobGroupAlertEnabled;
        this.maxMobAlerts = source.maxMobAlerts;
        this.groupAlertRangeDefault = source.groupAlertRangeDefault;
        this.groupAlertRanges = Collections.unmodifiableMap(new HashMap<>(source.groupAlertRanges));

        this.audioLoggingEnabled = source.audioLoggingEnabled;
        this.rangeLoggingEnabled = source.rangeLoggingEnabled;
        this.detectionLoggingEnabled = source.detectionLoggingEnabled;
        this.wardenLoggingEnabled = source.wardenLoggingEnabled;
        this.sculkLoggingEnabled = source.sculkLoggingEnabled;
        this.peacefulLoggingEnabled = source.peacefulLoggingEnabled;
        this.environmentalLoggingEnabled = source.environmentalLoggingEnabled;
        this.groupAlertLoggingEnabled = source.groupAlertLoggingEnabled;
    }

    /**
     * Immutable copy used by a logical voice event. The manager instance returned by
     * {@link SimpleVoiceMechanics#getConfigManager()} is itself one of these snapshots.
     */
    public static final class ConfigSnapshot extends ConfigManager {
        private ConfigSnapshot(ConfigManager source) {
            super(source);
        }
    }

    /** Volatile publication point shared by plugin reloads and hot-path readers. */
    public static final class SnapshotReference {
        private volatile ConfigSnapshot current;

        public ConfigSnapshot get() {
            return current;
        }

        public void publish(ConfigSnapshot snapshot) {
            current = Objects.requireNonNull(snapshot, "snapshot");
        }
    }

    /**
     * Captures this manager's values as an immutable snapshot. Published snapshots are never
     * changed by reloads or toggle writes.
     */
    public ConfigSnapshot snapshot() {
        if (this instanceof ConfigSnapshot configSnapshot) {
            return configSnapshot;
        }
        if (!loaded) {
            throw new IllegalStateException("Configuration has not been loaded");
        }
        return new ConfigSnapshot(this);
    }

    /**
     * Loads configuration from disk.
     */
    public void loadConfig() {
        if (frozenSnapshot) {
            if (plugin == null) {
                throw new IllegalStateException("This configuration snapshot has no plugin reload source");
            }
            plugin.reloadMechanicsConfig();
            return;
        }
        if (plugin == null) {
            throw new IllegalStateException("A plugin is required to load configuration from disk");
        }

        plugin.runSerializedConfigUpdate(() -> {
            ConfigUpdater.update(plugin.getDataFolder(), plugin.getResource("config.yml"), plugin.getLogger());
            plugin.reloadConfig();
            loadFrom(plugin.getConfig());
        });
    }

    private void loadFrom(FileConfiguration source) {
        config = source;
        loadGlobalSettings();
        loadMobHearingSettings();
        loadSculkSettings();
        loadEnvironmentalSettings();
        loadDebugSettings();
        serializedConfig = source.saveToString();
        config = null;
        loaded = true;
    }

    static ConfigSnapshot snapshotFrom(FileConfiguration source) {
        ConfigManager manager = new ConfigManager((SimpleVoiceMechanics) null);
        manager.loadFrom(source);
        return manager.snapshot();
    }

    private static Set<EntityType> immutableCopy(Set<EntityType> values) {
        return Collections.unmodifiableSet(new HashSet<>(values == null ? Set.of() : values));
    }

    /**
     * Loads global detection settings.
     */
    private void loadGlobalSettings() {
        defaultMaxRange = readNonNegativeDouble(PATH_DETECTION + ".max-range", 16.0);
        defaultMinRange = readNonNegativeDouble(PATH_DETECTION + ".min-range", 2.0);
        defaultMinRange = Math.min(defaultMinRange, defaultMaxRange);
        defaultFalloffCurve = readClampedDouble(PATH_DETECTION + ".falloff-curve", 1.0, 0.0, 2.0);
    }

    /**
     * Loads all mob hearing settings.
     */
    private void loadMobHearingSettings() {
        mobHearingEnabled = config.getBoolean(PATH_MOB_HEARING + ".enabled", true);

        // Hostile mobs
        loadHostileMobSettings();

        // Neutral mobs
        loadNeutralMobSettings();

        // Peaceful mobs
        loadPeacefulMobSettings();

        // Warden
        loadWardenSettings();
    }

    /**
     * Loads hostile mob settings.
     */
    private void loadHostileMobSettings() {
        String path = PATH_MOB_HEARING + ".hostile-mobs";

        hostileMobsEnabled = config.getBoolean(path + ".enabled", true);
        hostileVolumeThresholdDb = readClampedDouble(path + ".volume-threshold-db", -40.0, -127.0, 0.0);
        hostileMaxRange = getOptionalNonNegativeDouble(path + ".max-range");
        hostileMinRange = getOptionalNonNegativeDouble(path + ".min-range");
        hostileFalloffCurve = getOptionalClampedDouble(path + ".falloff-curve", 0.0, 2.0);
        hostileBlacklist = loadBlacklist(path + ".blacklist");

        String invisiblePath = path + ".invisible-players";
        invisiblePlayerInvestigationEnabled = config.getBoolean(invisiblePath + ".enabled", true);
        invisiblePlayerMovementTolerance = readNonNegativeDouble(invisiblePath + ".movement-tolerance", 1.5);
        invisiblePlayerInvestigationTimeout = readNonNegativeInt(invisiblePath + ".investigation-timeout", 8);
        invisiblePlayerAttackIfStillThere = config.getBoolean(invisiblePath + ".attack-if-still-there", true);

        String groupAlertPath = path + ".group-alert";
        mobGroupAlertEnabled = config.getBoolean(groupAlertPath + ".enabled", true);
        maxMobAlerts = readNonNegativeInt(groupAlertPath + ".max-alerts", 5);
        loadGroupAlertRanges(groupAlertPath + ".ranges");
    }

    private void loadGroupAlertRanges(String rangesPath) {
        groupAlertRangeDefault = readNonNegativeDouble(rangesPath + ".default", 16.0);
        Map<String, Double> ranges = new HashMap<>();
        ConfigurationSection section = config.getConfigurationSection(rangesPath);
        if (section != null) {
            for (String mobType : section.getKeys(false)) {
                if (!mobType.equalsIgnoreCase("default")) {
                    ranges.put(mobType.toLowerCase(Locale.ROOT),
                            readNonNegativeDouble(rangesPath + "." + mobType, groupAlertRangeDefault));
                }
            }
        }
        groupAlertRanges = ranges;
    }

    /**
     * Loads neutral mob settings.
     */
    private void loadNeutralMobSettings() {
        String path = PATH_MOB_HEARING + ".neutral-mobs";

        neutralMobsEnabled = config.getBoolean(path + ".enabled", true);
        neutralLookAtPlayer = config.getBoolean(path + ".look-at-player", true);
        neutralVolumeThresholdDb = readClampedDouble(path + ".volume-threshold-db", -35.0, -127.0, 0.0);
        neutralReactionChance = readClampedDouble(path + ".natural-behavior.reaction-chance", 0.6, 0.0, 1.0);
        neutralLookDuration = readNonNegativeInt(path + ".natural-behavior.look-duration", 8);
        neutralReactionCooldown = readNonNegativeInt(path + ".natural-behavior.reaction-cooldown", 3);
        neutralMaxRange = getOptionalNonNegativeDouble(path + ".max-range");
        neutralMinRange = getOptionalNonNegativeDouble(path + ".min-range");
        neutralFalloffCurve = getOptionalClampedDouble(path + ".falloff-curve", 0.0, 2.0);
        neutralBlacklist = loadBlacklist(path + ".blacklist");
    }

    /**
     * Loads peaceful mob settings.
     */
    private void loadPeacefulMobSettings() {
        String path = PATH_MOB_HEARING + ".peaceful-mobs";

        peacefulMobsEnabled = config.getBoolean(path + ".enabled", true);
        peacefulLookAtPlayer = config.getBoolean(path + ".look-at-player", true);
        peacefulVolumeThresholdDb = readClampedDouble(path + ".volume-threshold-db", -30.0, -127.0, 0.0);
        peacefulReactionChance = readClampedDouble(path + ".natural-behavior.reaction-chance", 0.7, 0.0, 1.0);
        peacefulLookDuration = readNonNegativeInt(path + ".natural-behavior.look-duration", 10);
        peacefulReactionCooldown = readNonNegativeInt(path + ".natural-behavior.reaction-cooldown", 3);
        peacefulMaxRange = getOptionalNonNegativeDouble(path + ".max-range");
        peacefulMinRange = getOptionalNonNegativeDouble(path + ".min-range");
        peacefulFalloffCurve = getOptionalClampedDouble(path + ".falloff-curve", 0.0, 2.0);
        peacefulBlacklist = loadBlacklist(path + ".blacklist");

        // Flee behavior (all in seconds from config)
        String fleePath = path + ".flee-behavior";
        fleeEnabled = config.getBoolean(fleePath + ".enabled", true);
        fleeVolumeDb = readClampedDouble(fleePath + ".flee-volume-db", -20.0, -127.0, 0.0);
        fleeDistance = readNonNegativeDouble(fleePath + ".flee-distance", 3.0);
        fleeDuration = readNonNegativeInt(fleePath + ".flee-duration", 3);  // seconds

        // Follow when sneaking (all in seconds from config)
        String followPath = path + ".follow-when-sneaking";
        followWhenSneakingEnabled = config.getBoolean(followPath + ".enabled", true);
        requireEyeContact = config.getBoolean(followPath + ".require-eye-contact", true);
        eyeContactRange = readNonNegativeDouble(followPath + ".eye-contact-range", 4.0);
        eyeContactMemory = readNonNegativeInt(followPath + ".eye-contact-memory", 5);  // seconds
        followDuration = readNonNegativeInt(followPath + ".duration", 60);  // seconds
        followMaxDistance = readNonNegativeDouble(followPath + ".max-distance", 12.0);
    }

    /**
     * Loads warden settings.
     */
    private void loadWardenSettings() {
        String path = PATH_MOB_HEARING + ".warden";

        wardenEnabled = config.getBoolean(path + ".enabled", true);
        wardenVolumeThresholdDb = readClampedDouble(path + ".volume-threshold-db", -50.0, -127.0, 0.0);
        wardenMaxRange = getOptionalNonNegativeDouble(path + ".max-range");
        wardenMinRange = getOptionalNonNegativeDouble(path + ".min-range");
        wardenFalloffCurve = getOptionalClampedDouble(path + ".falloff-curve", 0.0, 2.0);
    }

    /**
     * Loads sculk sensor settings.
     */
    private void loadSculkSettings() {
        sculkEnabled = config.getBoolean(PATH_SCULK + ".enabled", true);
        sculkVolumeThresholdDb = readClampedDouble(PATH_SCULK + ".volume-threshold-db", -20.0, -127.0, 0.0);
        sculkMaxRange = getOptionalNonNegativeDouble(PATH_SCULK + ".max-range");
        sculkMinRange = getOptionalNonNegativeDouble(PATH_SCULK + ".min-range");
        sculkFalloffCurve = getOptionalClampedDouble(PATH_SCULK + ".falloff-curve", 0.0, 2.0);
        sculkCooldown = readNonNegativeLong(PATH_SCULK + ".cooldown", 1000);
        sculkMaxScanRadius = readNonNegativeInt(PATH_SCULK + ".max-scan-radius", 64);

        String visualsPath = PATH_SCULK + ".visuals";
        sculkVibrationParticle = config.getBoolean(visualsPath + ".vibration-particle", true);
        sculkVibrationMinArrivalTicks = readNonNegativeInt(visualsPath + ".min-arrival-ticks", 5);
        sculkVibrationMaxArrivalTicks = Math.max(
                sculkVibrationMinArrivalTicks,
                readNonNegativeInt(visualsPath + ".max-arrival-ticks", 40)
        );
    }

    /**
     * Loads environmental modifier settings.
     */
    private void loadEnvironmentalSettings() {
        environmentalModifiersEnabled = config.getBoolean(PATH_ENVIRONMENTAL + ".enabled", true);
        biomeModifiersEnabled = config.getBoolean(PATH_ENVIRONMENTAL + ".biome-modifiers.enabled", true);
        timeModifiersEnabled = config.getBoolean(PATH_ENVIRONMENTAL + ".time-modifiers.enabled", true);
    }

    /**
     * Loads debug logging flags.
     */
    private void loadDebugSettings() {
        audioLoggingEnabled = config.getBoolean("debug.audio-logging", false);
        rangeLoggingEnabled = config.getBoolean("debug.range-logging", false);
        detectionLoggingEnabled = config.getBoolean("debug.detection-logging", false);
        wardenLoggingEnabled = config.getBoolean("debug.warden-logging", false);
        sculkLoggingEnabled = config.getBoolean("debug.sculk-logging", false);
        peacefulLoggingEnabled = config.getBoolean("debug.peaceful-logging", false);
        environmentalLoggingEnabled = config.getBoolean("debug.environmental-logging", false);
        groupAlertLoggingEnabled = config.getBoolean("debug.group-alert-logging", false);
    }

    /**
     * Gets optional double from config (returns null if not set or null).
     */
    private Double getOptionalNonNegativeDouble(String path) {
        if (!config.isSet(path) || config.getString(path) == null ||
                config.getString(path).equalsIgnoreCase("null")) {
            return null;
        }
        return Math.max(0.0, config.getDouble(path));
    }

    private Double getOptionalClampedDouble(String path, double min, double max) {
        if (!config.isSet(path) || config.getString(path) == null ||
                config.getString(path).equalsIgnoreCase("null")) {
            return null;
        }
        return clamp(config.getDouble(path), min, max);
    }

    private double readNonNegativeDouble(String path, double defaultValue) {
        return Math.max(0.0, config.getDouble(path, defaultValue));
    }

    private int readNonNegativeInt(String path, int defaultValue) {
        return Math.max(0, config.getInt(path, defaultValue));
    }

    private long readNonNegativeLong(String path, long defaultValue) {
        return Math.max(0L, config.getLong(path, defaultValue));
    }

    private double readClampedDouble(String path, double defaultValue, double min, double max) {
        return clamp(config.getDouble(path, defaultValue), min, max);
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Loads entity type blacklist from config.
     */
    private Set<EntityType> loadBlacklist(String path) {
        Set<EntityType> blacklist = new HashSet<>();
        List<String> list = config.getStringList(path);

        for (String typeName : list) {
            try {
                EntityType type = EntityType.valueOf(typeName.toUpperCase());
                blacklist.add(type);
            } catch (IllegalArgumentException e) {
                if (plugin != null) {
                    plugin.getLogger().warning("Invalid entity type in blacklist: " + typeName);
                }
            }
        }

        return blacklist;
    }

    /**
     * Reloads configuration.
     */
    public void reload() {
        plugin.reloadMechanicsConfig();
    }

    // ==================== GETTERS ====================

    // Global settings
    public double getDefaultMaxRange() { return defaultMaxRange; }
    public double getDefaultMinRange() { return defaultMinRange; }
    public double getDefaultFalloffCurve() { return defaultFalloffCurve; }

    // Mob hearing
    public boolean isMobHearingEnabled() { return mobHearingEnabled; }

    // Hostile mobs
    public boolean isHostileMobsEnabled() { return hostileMobsEnabled; }
    public double getHostileMaxRange() { return hostileMaxRange != null ? hostileMaxRange : defaultMaxRange; }
    public double getHostileMinRange() { return Math.min(hostileMinRange != null ? hostileMinRange : defaultMinRange, getHostileMaxRange()); }
    public double getHostileFalloffCurve() { return hostileFalloffCurve != null ? hostileFalloffCurve : defaultFalloffCurve; }
    public double getHostileVolumeThresholdDb() { return hostileVolumeThresholdDb; }
    public boolean isHostileBlacklisted(EntityType type) { return hostileBlacklist.contains(type); }
    public boolean isInvisiblePlayerInvestigationEnabled() { return invisiblePlayerInvestigationEnabled; }
    public double getInvisiblePlayerMovementTolerance() { return invisiblePlayerMovementTolerance; }
    public int getInvisiblePlayerInvestigationTimeout() { return invisiblePlayerInvestigationTimeout; }
    public boolean shouldInvisiblePlayerAttackIfStillThere() { return invisiblePlayerAttackIfStillThere; }

    // Neutral mobs
    public boolean isNeutralMobsEnabled() { return neutralMobsEnabled; }
    public boolean shouldNeutralLookAtPlayer() { return neutralLookAtPlayer; }
    public double getNeutralMaxRange() { return neutralMaxRange != null ? neutralMaxRange : defaultMaxRange; }
    public double getNeutralMinRange() { return Math.min(neutralMinRange != null ? neutralMinRange : defaultMinRange, getNeutralMaxRange()); }
    public double getNeutralFalloffCurve() { return neutralFalloffCurve != null ? neutralFalloffCurve : defaultFalloffCurve; }
    public double getNeutralVolumeThresholdDb() { return neutralVolumeThresholdDb; }
    public double getNeutralReactionChance() { return neutralReactionChance; }
    public int getNeutralLookDurationTicks() { return neutralLookDuration * 20; }  // seconds to ticks
    public long getNeutralReactionCooldownMs() { return neutralReactionCooldown * 1000L; }  // seconds to ms
    public boolean isNeutralBlacklisted(EntityType type) { return neutralBlacklist.contains(type); }

    // Peaceful mobs
    public boolean isPeacefulMobsEnabled() { return peacefulMobsEnabled; }
    public boolean shouldPeacefulLookAtPlayer() { return peacefulLookAtPlayer; }
    public double getPeacefulMaxRange() { return peacefulMaxRange != null ? peacefulMaxRange : defaultMaxRange; }
    public double getPeacefulMinRange() { return Math.min(peacefulMinRange != null ? peacefulMinRange : defaultMinRange, getPeacefulMaxRange()); }
    public double getPeacefulFalloffCurve() { return peacefulFalloffCurve != null ? peacefulFalloffCurve : defaultFalloffCurve; }
    public double getPeacefulVolumeThresholdDb() { return peacefulVolumeThresholdDb; }
    public double getPeacefulReactionChance() { return peacefulReactionChance; }
    public int getPeacefulLookDurationTicks() { return peacefulLookDuration * 20; }  // seconds to ticks
    public long getPeacefulReactionCooldownMs() { return peacefulReactionCooldown * 1000L; }  // seconds to ms
    public boolean isPeacefulBlacklisted(EntityType type) { return peacefulBlacklist.contains(type); }
    // Flee behavior
    public boolean isFleeEnabled() { return fleeEnabled; }
    public double getFleeVolumeDb() { return fleeVolumeDb; }
    public double getFleeDistance() { return fleeDistance; }
    public int getFleeDurationTicks() { return fleeDuration * 20; }  // seconds to ticks
    // Follow behavior
    public boolean isFollowWhenSneakingEnabled() { return followWhenSneakingEnabled; }
    public boolean requiresEyeContact() { return requireEyeContact; }
    public double getEyeContactRange() { return eyeContactRange; }
    public long getEyeContactMemoryMs() { return eyeContactMemory * 1000L; }  // seconds to ms
    public int getFollowDuration() { return followDuration; }  // already in seconds
    public double getFollowMaxDistance() { return followMaxDistance; }

    // Warden
    public boolean isWardenEnabled() { return wardenEnabled; }
    public double getWardenMaxRange() { return wardenMaxRange != null ? wardenMaxRange : defaultMaxRange; }
    public double getWardenMinRange() { return Math.min(wardenMinRange != null ? wardenMinRange : defaultMinRange, getWardenMaxRange()); }
    public double getWardenFalloffCurve() { return wardenFalloffCurve != null ? wardenFalloffCurve : defaultFalloffCurve; }
    public double getWardenVolumeThresholdDb() { return wardenVolumeThresholdDb; }

    // Sculk
    public boolean isSculkEnabled() { return sculkEnabled; }
    public double getSculkMaxRange() { return sculkMaxRange != null ? sculkMaxRange : defaultMaxRange; }
    public double getSculkMinRange() { return Math.min(sculkMinRange != null ? sculkMinRange : defaultMinRange, getSculkMaxRange()); }
    public double getSculkFalloffCurve() { return sculkFalloffCurve != null ? sculkFalloffCurve : defaultFalloffCurve; }
    public double getSculkVolumeThresholdDb() { return sculkVolumeThresholdDb; }
    public long getSculkCooldown() { return sculkCooldown; }
    public int getSculkMaxScanRadius() { return sculkMaxScanRadius; }
    public boolean isSculkVibrationParticleEnabled() { return sculkVibrationParticle; }
    public int getSculkVibrationMinArrivalTicks() { return sculkVibrationMinArrivalTicks; }
    public int getSculkVibrationMaxArrivalTicks() { return sculkVibrationMaxArrivalTicks; }

    // Environmental modifiers
    public boolean isEnvironmentalModifiersEnabled() { return environmentalModifiersEnabled; }
    public boolean isWeatherModifiersEnabled() { return false; }

    // Legacy compatibility (deprecated)
    @Deprecated
    public boolean isHostileMobHearingEnabled() { return hostileMobsEnabled; }
    @Deprecated
    public boolean isWardenHearingEnabled() { return wardenEnabled; }
    @Deprecated
    public boolean isSculkHearingEnabled() { return sculkEnabled; }
    @Deprecated
    public double getHearingRange() { return defaultMaxRange; }
    @Deprecated
    public float getVolumeThreshold() { return 0.0f; }  // No longer used
    @Deprecated
    public double getMinVolumeForDetection() { return 0.0; }  // No longer used
    @Deprecated
    public double getVolumeThresholdDb() { return hostileVolumeThresholdDb; }  // Use category-specific

    /**
     * Gets a detached copy of the loaded YAML configuration. Mutating this copy does not change
     * the live snapshot or write to disk; use the controlled setters or reload command to update it.
     */
    public FileConfiguration getConfig() {
        String yaml = serializedConfig;
        if (yaml == null && plugin != null) {
            yaml = plugin.getConfig().saveToString();
        }
        YamlConfiguration copy = new YamlConfiguration();
        if (yaml == null || yaml.isEmpty()) {
            return copy;
        }
        try {
            copy.loadFromString(yaml);
        } catch (InvalidConfigurationException exception) {
            throw new IllegalStateException("The loaded configuration snapshot is invalid", exception);
        }
        return copy;
    }

    // Setters for commands
    public void setMobHearingEnabled(boolean enabled) {
        saveToggle(PATH_MOB_HEARING, enabled);
    }

    public void setSculkHearingEnabled(boolean enabled) {
        saveToggle(PATH_SCULK, enabled);
    }

    public void setEnvironmentalModifiersEnabled(boolean enabled) {
        saveToggle(PATH_ENVIRONMENTAL, enabled);
    }

    private void saveToggle(String path, boolean enabled) {
        if (plugin == null) {
            throw new IllegalStateException("This configuration snapshot has no plugin update source");
        }
        plugin.setMechanicsSetting(path + ".enabled", enabled);
    }

    public boolean isBiomeModifiersEnabled() {
        return biomeModifiersEnabled && environmentalModifiersEnabled;
    }

    public boolean isTimeModifiersEnabled() {
        return timeModifiersEnabled && environmentalModifiersEnabled;
    }

    // Mob Group Alert
    public boolean isMobGroupAlertEnabled() {
        return mobGroupAlertEnabled;
    }

    public int getMaxMobAlerts() {
        return maxMobAlerts;
    }

    public double getGroupAlertRange(String mobType) {
        if (mobType == null) {
            return groupAlertRangeDefault;
        }
        return groupAlertRanges.getOrDefault(mobType.toLowerCase(Locale.ROOT), groupAlertRangeDefault);
    }

    // Debug
    public boolean isAudioLoggingEnabled() { return audioLoggingEnabled; }
    public boolean isRangeLoggingEnabled() { return rangeLoggingEnabled; }
    public boolean isDetectionLoggingEnabled() { return detectionLoggingEnabled; }
    public boolean isWardenLoggingEnabled() { return wardenLoggingEnabled; }
    public boolean isSculkLoggingEnabled() { return sculkLoggingEnabled; }
    public boolean isPeacefulLoggingEnabled() { return peacefulLoggingEnabled; }
    public boolean isEnvironmentalLoggingEnabled() { return environmentalLoggingEnabled; }
    public boolean isGroupAlertLoggingEnabled() { return groupAlertLoggingEnabled; }
}
