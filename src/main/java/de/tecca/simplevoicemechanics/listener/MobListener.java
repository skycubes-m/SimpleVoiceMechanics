package de.tecca.simplevoicemechanics.listener;

import de.tecca.simplevoicemechanics.SimpleVoiceMechanics;
import de.tecca.simplevoicemechanics.api.MobReactionType;
import de.tecca.simplevoicemechanics.api.VoiceMobReactionContext;
import de.tecca.simplevoicemechanics.event.VoiceDetectedEvent;
import de.tecca.simplevoicemechanics.manager.ConfigManager;
import de.tecca.simplevoicemechanics.service.DetectionResult;
import de.tecca.simplevoicemechanics.service.DetectionService;
import de.tecca.simplevoicemechanics.service.InvestigationMath;
import de.tecca.simplevoicemechanics.util.*;
import org.bukkit.*;
import org.bukkit.block.Biome;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Handles mob reactions to voice detection with category-based behavior.
 *
 * <p>Mob categories:
 * <ul>
 *   <li>Hostile: Attack player (Zombies, Skeletons, Creepers, etc.)</li>
 *   <li>Neutral: Look at player (Piglins, Zombified Piglins, etc.)</li>
 *   <li>Peaceful: Look at player, follow when sneaking (Cows, Sheep, etc.)</li>
 *   <li>Warden: Special anger-based behavior</li>
 * </ul>
 *
 * <p>New Features (v1.3.0):
 * <ul>
 *   <li>Biome-specific modifiers (caves echo, forests dampen)</li>
 *   <li>Time-of-day modifiers (night = more sensitive)</li>
 *   <li>Mob group alerting (zombies call hordes)</li>
 * </ul>
 *
 * @author Tecca
 * @version 1.3.0
 */
public class MobListener implements Listener {

    private static final String FOLLOW_META_KEY = "svm_following";
    private static final String FOLLOW_PLAYER_KEY = "svm_follow_player";
    private static final String EYE_CONTACT_META_KEY = "svm_eye_contact";
    private static final String EYE_CONTACT_TIME_KEY = "svm_eye_contact_time";
    private static final String FLEE_META_KEY = "svm_fleeing";
    private static final double INVESTIGATION_ARRIVAL_DISTANCE = 2.5;

    private final SimpleVoiceMechanics plugin;

    // Tracks which mobs are currently following which players
    private final Map<UUID, Follow> followingMobs = new ConcurrentHashMap<>();

    // Reaction cooldowns to prevent rapid re-triggering
    private final Map<UUID, Long> reactionCooldowns = new ConcurrentHashMap<>();

    // Hostile mobs investigating invisible players by last heard location
    private final Map<UUID, HostileInvestigation> hostileInvestigations = new ConcurrentHashMap<>();
    private final AtomicLong hostileInvestigationOrder = new AtomicLong();

    public MobListener(SimpleVoiceMechanics plugin) {
        this.plugin = plugin;
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            long cutoff = System.currentTimeMillis() - 30000L;
            reactionCooldowns.entrySet().removeIf(entry -> entry.getValue() < cutoff);
        }, 20L, 20L);
    }

    /**
     * Handles voice detection events for mob mechanics.
     */
    @EventHandler
    public void onVoiceDetected(VoiceDetectedEvent event) {
        if (event.isCancelled()) {
            return;
        }

        Player player = event.getPlayer();
        Location eventLocation = event.getLocation();
        if (!VoiceEventOwnership.isSupported(
                player,
                eventLocation,
                candidate -> Bukkit.isOwnedByCurrentRegion(candidate),
                location -> Bukkit.isOwnedByCurrentRegion(location))) {
            return;
        }

        if (!player.isOnline() || !player.isValid() || player.getWorld() != eventLocation.getWorld()) {
            return;
        }

        // The event position is validated, but the live player position is the canonical snapshot
        // used for all mechanics so movement before dispatch cannot mix old coordinates with new state.
        Location playerLoc = player.getLocation().clone();
        if (playerLoc.getWorld() != eventLocation.getWorld() || !Bukkit.isOwnedByCurrentRegion(playerLoc)) {
            return;
        }

        // Only detect Survival/Adventure players
        if (!isValidGameMode(player)) {
            return;
        }

        ConfigManager.ConfigSnapshot config = event.captureConfigSnapshot(plugin.getConfigManager());
        if (!config.isMobHearingEnabled()) {
            return;
        }

        double decibels = event.getDecibels();
        boolean isSneaking = player.isSneaking();

        // Apply environmental modifiers
        double modifiedDecibels = applyEnvironmentalModifiers(playerLoc, decibels, config);
        processNearbyMobs(player, playerLoc, isSneaking, modifiedDecibels, config);
    }

    /**
     * Applies environmental modifiers (biome + time) to audio level.
     */
    private double applyEnvironmentalModifiers(Location loc, double decibels, ConfigManager.ConfigSnapshot config) {
        if (!config.isBiomeModifiersEnabled() && !config.isTimeModifiersEnabled()) {
            return decibels;
        }

        World world = loc.getWorld();

        double adjustment = 0.0;

        // Biome modifiers
        if (config.isBiomeModifiersEnabled()) {
            Biome biome = loc.getBlock().getBiome();
            adjustment += BiomeModifier.getThresholdAdjustment(biome);
        }

        // Time modifiers
        if (config.isTimeModifiersEnabled()) {
            adjustment += TimeModifier.getThresholdAdjustment(world);
        }

        // Adjust decibels (positive adjustment = easier detection)
        double modified = decibels - adjustment;

        // Debug logging
        if (config.isEnvironmentalLoggingEnabled()) {
            plugin.getLogger().info(String.format(
                    "Environmental modifiers | Original: %.1f dB | Adjustment: %+.1f dB | Modified: %.1f dB",
                    decibels, adjustment, modified
            ));
        }

        return modified;
    }

    /**
     * Applies environmental range multiplier.
     */
    private double applyRangeMultiplier(Location location, double baseRange, ConfigManager.ConfigSnapshot config) {
        if (!config.isBiomeModifiersEnabled() && !config.isTimeModifiersEnabled()) {
            return baseRange;
        }

        World world = location.getWorld();

        double multiplier = 1.0;

        // Biome modifiers
        if (config.isBiomeModifiersEnabled()) {
            Biome biome = location.getBlock().getBiome();
            multiplier *= BiomeModifier.getRangeMultiplier(biome);
        }

        // Time modifiers
        if (config.isTimeModifiersEnabled()) {
            multiplier *= TimeModifier.getRangeMultiplier(world);
        }

        return baseRange * multiplier;
    }

    /**
     * Checks if a mob is on reaction cooldown.
     */
    private boolean isOnReactionCooldown(Mob mob, long cooldownMs) {
        Long lastReaction = reactionCooldowns.get(mob.getUniqueId());
        if (lastReaction == null) {
            return false;
        }

        long currentTime = System.currentTimeMillis();
        return (currentTime - lastReaction) < cooldownMs;
    }

    /**
     * Sets reaction cooldown for a mob.
     */
    private void setReactionCooldown(Mob mob) {
        reactionCooldowns.put(mob.getUniqueId(), System.currentTimeMillis());
    }

    /**
     * Makes mob look at location with scheduled stop after duration.
     */
    private void makeMobLookAtWithDuration(Mob mob, Location target, int durationTicks) {
        // Start looking
        makeMobLookAt(mob, target);

        // Schedule stop looking after duration
        mob.getScheduler().runDelayed(plugin, task -> {
            if (mob.isValid()) {
                mob.getPathfinder().stopPathfinding();
            }
        }, null, Math.max(1L, durationTicks));
    }

    /**
     * Checks if the player is in a valid gamemode for detection.
     */
    private boolean isValidGameMode(Player player) {
        GameMode mode = player.getGameMode();
        return mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE;
    }

    /**
     * Checks entity ownership before reading either entity, then ensures a callback did not move
     * the speaker away from the location used to calculate this reaction.
     */
    private boolean isLocalReactionPair(Player player, Mob mob, Location expectedPlayerLocation) {
        if (player == null || mob == null || expectedPlayerLocation == null ||
                expectedPlayerLocation.getWorld() == null ||
                !Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(mob)) {
            return false;
        }
        if (!player.isOnline() || !player.isValid() || !mob.isValid() || !isValidGameMode(player)) {
            return false;
        }

        Location currentPlayerLocation = player.getLocation();
        return currentPlayerLocation.getWorld() == expectedPlayerLocation.getWorld() &&
                currentPlayerLocation.getX() == expectedPlayerLocation.getX() &&
                currentPlayerLocation.getY() == expectedPlayerLocation.getY() &&
                currentPlayerLocation.getZ() == expectedPlayerLocation.getZ() &&
                mob.getWorld() == expectedPlayerLocation.getWorld();
    }

    /**
     * Keeps a group investigation tied to both its original alerting mob and the candidate being
     * investigated. Check the origin first so a stale alert stops before candidate state is read.
     */
    private boolean isLocalInvestigationPair(Player player, Mob alertOrigin, Mob candidate,
                                             Location expectedPlayerLocation) {
        return isLocalReactionPair(player, alertOrigin, expectedPlayerLocation) &&
                (alertOrigin == candidate || isLocalReactionPair(player, candidate, expectedPlayerLocation));
    }

    /**
     * Checks if the player is currently invisible.
     */
    private boolean isInvisible(Player player) {
        return player.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    /**
     * Processes all mobs near the voice location.
     */
    private void processNearbyMobs(Player player, Location loc, boolean isSneaking, double decibels,
                                   ConfigManager.ConfigSnapshot config) {
        double maxCheckRange = calculateMaxMobCheckRange(loc, decibels, config);

        for (Mob mob : RegionMobs.nearby(loc, maxCheckRange)) {
            if (!isLocalReactionPair(player, mob, loc)) {
                continue;
            }
            processMob(mob, player, loc, isSneaking, decibels, config);
        }
    }

    /**
     * Processes a single mob's reaction to voice.
     */
    private void processMob(Mob mob, Player player, Location playerLoc, boolean isSneaking, double decibels,
                            ConfigManager.ConfigSnapshot config) {
        EntityType type = mob.getType();

        // Determine mob category and process accordingly
        if (type == EntityType.WARDEN) {
            if (config.isWardenEnabled()) {
                processWarden((Warden) mob, player, playerLoc, decibels, config);
            }
        } else if (MobCategory.isNeutral(type)) {
            processNeutralMob(mob, player, playerLoc, decibels, config);
        } else if (MobCategory.isHostile(type)) {
            processHostileMob(mob, player, playerLoc, decibels, config);
        } else if (MobCategory.isPeaceful(type)) {
            processPeacefulMob(mob, player, playerLoc, isSneaking, decibels, config);
        }
    }

    /**
     * Processes Warden special behavior.
     */
    private void processWarden(Warden warden, Player player, Location playerLoc, double decibels,
                               ConfigManager.ConfigSnapshot config) {
        double distance = warden.getLocation().distance(playerLoc);
        double maxRange = applyRangeMultiplier(playerLoc, config.getWardenMaxRange(), config);
        double minRange = applyRangeMultiplier(playerLoc, config.getWardenMinRange(), config);
        double falloffCurve = config.getWardenFalloffCurve();
        double volumeThresholdDb = config.getWardenVolumeThresholdDb();
        DetectionResult detection = DetectionService.calculate(
                distance, minRange, maxRange, falloffCurve, decibels, volumeThresholdDb
        );

        if (!detection.canAttemptDetection() || !RandomProvider.passes(detection.getChance())) {
            return;
        }

        VoiceMobReactionContext context = callMobReactionHooks(
                player, warden, MobReactionType.WARDEN_ANGER, detection, decibels, playerLoc
        );
        if (context == null || !isLocalReactionPair(player, warden, playerLoc)) {
            return;
        }

        // Calculate anger based on distance and volume
        int angerIncrease = RangeCalculator.calculateWardenAnger(
                distance, minRange, maxRange, context.getEffectiveDecibels(), volumeThresholdDb
        );
        warden.increaseAnger(player, angerIncrease);
        if (!isLocalReactionPair(player, warden, playerLoc)) {
            return;
        }

        // Debug logging
        if (config.isWardenLoggingEnabled()) {
            plugin.getLogger().info(String.format(
                    "Warden anger +%d | %s",
                    angerIncrease,
                    detection.getDebugInfo()
            ));
        }
    }

    /**
     * Calculates the largest entity search radius needed by enabled mob categories.
     */
    private double calculateMaxMobCheckRange(Location playerLoc, double decibels, ConfigManager.ConfigSnapshot config) {
        double maxCheckRange = 0.0;

        if (config.isHostileMobsEnabled()) {
            maxCheckRange = Math.max(maxCheckRange, RangeCalculator.calculateEffectiveRange(
                    applyRangeMultiplier(playerLoc, config.getHostileMaxRange(), config),
                    decibels,
                    config.getHostileVolumeThresholdDb()
            ));
        }

        if (config.isNeutralMobsEnabled()) {
            maxCheckRange = Math.max(maxCheckRange, RangeCalculator.calculateEffectiveRange(
                    applyRangeMultiplier(playerLoc, config.getNeutralMaxRange(), config),
                    decibels,
                    config.getNeutralVolumeThresholdDb()
            ));
        }

        if (config.isPeacefulMobsEnabled()) {
            maxCheckRange = Math.max(maxCheckRange, RangeCalculator.calculateEffectiveRange(
                    applyRangeMultiplier(playerLoc, config.getPeacefulMaxRange(), config),
                    decibels,
                    config.getPeacefulVolumeThresholdDb()
            ));
        }

        if (config.isWardenEnabled()) {
            maxCheckRange = Math.max(maxCheckRange, RangeCalculator.calculateEffectiveRange(
                    applyRangeMultiplier(playerLoc, config.getWardenMaxRange(), config),
                    decibels,
                    config.getWardenVolumeThresholdDb()
            ));
        }

        return maxCheckRange;
    }

    /**
     * Processes hostile mob behavior with group alerting.
     */
    private void processHostileMob(Mob mob, Player player, Location playerLoc, double decibels,
                                   ConfigManager.ConfigSnapshot config) {
        if (!config.isHostileMobsEnabled()) {
            return;
        }

        if (config.isHostileBlacklisted(mob.getType())) {
            return;
        }

        // Check if mob can attack (not tamed, not baby)
        if (!MobCondition.canAttack(mob)) {
            return;
        }

        double distance = mob.getLocation().distance(playerLoc);
        double maxRange = applyRangeMultiplier(playerLoc, config.getHostileMaxRange(), config);
        double minRange = applyRangeMultiplier(playerLoc, config.getHostileMinRange(), config);
        double falloffCurve = config.getHostileFalloffCurve();
        double volumeThresholdDb = config.getHostileVolumeThresholdDb();
        DetectionResult detection = DetectionService.calculate(
                distance, minRange, maxRange, falloffCurve, decibels, volumeThresholdDb
        );

        if (!detection.canAttemptDetection() || !RandomProvider.passes(detection.getChance())) {
            return;
        }

        if (isInvisible(player) && config.isInvisiblePlayerInvestigationEnabled()) {
            processInvisibleHostileMob(mob, player, playerLoc, detection, decibels, config);
            return;
        }

        VoiceMobReactionContext targetContext = callMobReactionHooks(
                player, mob, MobReactionType.HOSTILE_TARGET, detection, decibels, playerLoc
        );
        if (targetContext == null || !isLocalReactionPair(player, mob, playerLoc)) {
            return;
        }

        // Target player
        if (mob.getTarget() == null) {
            mob.setTarget(player);
        }

        if (!isLocalReactionPair(player, mob, playerLoc)) {
            return;
        }

        // NEW FEATURE: Mob group alerting
        if (config.isMobGroupAlertEnabled() && MobGroupAlert.isSocialMob(mob.getType())) {
            VoiceMobReactionContext groupContext = callMobReactionHooks(
                    player, mob, MobReactionType.GROUP_ALERT, detection, targetContext.getEffectiveDecibels(),
                    playerLoc
            );
            if (groupContext == null || !isLocalReactionPair(player, mob, playerLoc)) {
                return;
            }

            int maxAlerts = Math.min(
                    config.getMaxMobAlerts(),
                    MobGroupAlert.calculateAlertCount(distance, minRange, maxRange)
            );
            double alertRange = config.getGroupAlertRange(mob.getType().name());
            int alerted = MobGroupAlert.alertNearbyMobs(mob, player, maxAlerts, alertRange, playerLoc);

            if (!isLocalReactionPair(player, mob, playerLoc)) {
                return;
            }

            if (alerted > 0 && config.isGroupAlertLoggingEnabled()) {
                plugin.getLogger().info(String.format(
                        "%s alerted %d nearby %s(s)",
                        mob.getType(), alerted, mob.getType()
                ));
            }
        }

        // Debug logging
        if (config.isDetectionLoggingEnabled()) {
            plugin.getLogger().info(String.format(
                    "Hostile %s detected | %s",
                    mob.getType(),
                    detection.getDebugInfo()
            ));
        }
    }

    /**
     * Processes hostile detection for invisible players using last-heard-location investigation.
     */
    private void processInvisibleHostileMob(Mob mob, Player player, Location heardLocation,
                                            DetectionResult detection, double decibels,
                                            ConfigManager.ConfigSnapshot config) {
        if (!startHostileInvestigation(mob, mob, player, heardLocation, detection, decibels, config)) {
            return;
        }

        if (isLocalReactionPair(player, mob, heardLocation) && config.isMobGroupAlertEnabled() &&
                MobGroupAlert.isSocialMob(mob.getType())) {
            VoiceMobReactionContext groupContext = callMobReactionHooks(
                    player, mob, MobReactionType.GROUP_ALERT, detection, decibels, heardLocation
            );
            if (groupContext == null || !isLocalReactionPair(player, mob, heardLocation)) {
                return;
            }

            int maxAlerts = Math.min(
                    config.getMaxMobAlerts(),
                    MobGroupAlert.calculateAlertCount(
                            detection.getDistance(),
                            detection.getConfiguredMinRange(),
                            detection.getConfiguredMaxRange()
                    )
            );
            double alertRange = config.getGroupAlertRange(mob.getType().name());
            int alerted = alertNearbyMobsToInvestigate(
                    mob, player, heardLocation, detection, decibels, maxAlerts, alertRange, config
            );

            if (!isLocalReactionPair(player, mob, heardLocation)) {
                return;
            }

            if (alerted > 0 && config.isGroupAlertLoggingEnabled()) {
                plugin.getLogger().info(String.format(
                        "%s alerted %d nearby %s(s) to investigate voice",
                        mob.getType(), alerted, mob.getType()
                ));
            }
        }

        if (config.isDetectionLoggingEnabled()) {
            plugin.getLogger().info(String.format(
                    "Hostile %s investigating invisible player | %s",
                    mob.getType(),
                    detection.getDebugInfo()
            ));
        }
    }

    /**
     * Starts last-heard-location investigation if integration hooks allow it.
     */
    private boolean startHostileInvestigation(Mob mob, Mob alertOrigin, Player player, Location heardLocation,
                                             DetectionResult detection, double decibels,
                                             ConfigManager.ConfigSnapshot config) {
        if (!isLocalInvestigationPair(player, alertOrigin, mob, heardLocation)) {
            return false;
        }
        UUID mobId = mob.getUniqueId();
        long requestOrder = hostileInvestigationOrder.incrementAndGet();
        VoiceMobReactionContext context = callMobReactionHooks(
                player, mob, MobReactionType.HOSTILE_INVESTIGATE, detection, decibels, heardLocation
        );
        if (context == null || !isLocalInvestigationPair(player, alertOrigin, mob, heardLocation) ||
                hasNewerHostileInvestigation(mobId, requestOrder)) {
            return false;
        }

        Location target = heardLocation.clone();
        clearInvestigationTarget(mob, player);
        if (!isLocalInvestigationPair(player, alertOrigin, mob, heardLocation) ||
                hasNewerHostileInvestigation(mobId, requestOrder)) {
            return false;
        }
        HostileInvestigation investigation = new HostileInvestigation(
                player, target, System.currentTimeMillis(), requestOrder
        );
        AtomicBoolean scheduleInvestigation = new AtomicBoolean();
        HostileInvestigation published = hostileInvestigations.compute(mobId, (id, current) -> {
            if (current != null && current.requestOrder > requestOrder) {
                return current;
            }
            scheduleInvestigation.set(current == null);
            return investigation;
        });
        if (published != investigation) {
            return false;
        }
        if (scheduleInvestigation.get()) {
            var task = mob.getScheduler().runAtFixedRate(plugin, scheduled -> {
                if (updateHostileInvestigation(mob, hostileInvestigations.get(mobId))) {
                    hostileInvestigations.remove(mobId);
                    scheduled.cancel();
                }
            }, () -> hostileInvestigations.remove(mobId), 20L, 20L);
            if (task == null) {
                hostileInvestigations.remove(mobId, investigation);
                return false;
            }
            if (!isLocalInvestigationPair(player, alertOrigin, mob, heardLocation)) {
                if (hostileInvestigations.remove(mobId, investigation)) {
                    task.cancel();
                }
                return false;
            }
        }
        if (!isLocalInvestigationPair(player, alertOrigin, mob, heardLocation) ||
                hasNewerHostileInvestigation(mobId, requestOrder)) {
            return false;
        }
        mob.getPathfinder().moveTo(target);
        return true;
    }

    private boolean hasNewerHostileInvestigation(UUID mobId, long requestOrder) {
        HostileInvestigation current = hostileInvestigations.get(mobId);
        return current != null && current.requestOrder > requestOrder;
    }

    /**
     * Alerts same-type mobs to investigate the invisible player's last heard location.
     */
    private int alertNearbyMobsToInvestigate(Mob alertingMob, Player player, Location heardLocation,
                                             DetectionResult detection, double decibels,
                                             int maxAlerts, double alertRange,
                                             ConfigManager.ConfigSnapshot config) {
        if (!isLocalReactionPair(player, alertingMob, heardLocation)) {
            return 0;
        }
        Location mobLoc = alertingMob.getLocation();
        double safeAlertRange = Math.max(0.0, alertRange);
        int alerted = 0;

        for (Mob nearbyMob : RegionMobs.nearby(mobLoc, safeAlertRange)) {
            if (alerted >= maxAlerts) {
                break;
            }

            if (!isLocalReactionPair(player, alertingMob, heardLocation)) {
                break;
            }
            if (!isLocalReactionPair(player, nearbyMob, heardLocation) || nearbyMob.equals(alertingMob) ||
                    nearbyMob.getType() != alertingMob.getType()) {
                continue;
            }

            if (!MobCondition.canAttack(nearbyMob)) {
                continue;
            }

            boolean started = startHostileInvestigation(
                    nearbyMob, alertingMob, player, heardLocation, detection, decibels, config
            );
            if (!isLocalReactionPair(player, alertingMob, heardLocation)) {
                break;
            }
            if (started) {
                alerted++;
            }
        }

        return alerted;
    }

    /**
     * Processes neutral mob behavior (look at player).
     */
    private void processNeutralMob(Mob mob, Player player, Location playerLoc, double decibels,
                                   ConfigManager.ConfigSnapshot config) {

        if (!config.isNeutralMobsEnabled()) {
            return;
        }

        if (config.isNeutralBlacklisted(mob.getType())) {
            return;
        }

        // Check reaction cooldown
        if (isOnReactionCooldown(mob, config.getNeutralReactionCooldownMs())) {
            return;
        }

        double distance = mob.getLocation().distance(playerLoc);
        double maxRange = applyRangeMultiplier(playerLoc, config.getNeutralMaxRange(), config);
        double minRange = applyRangeMultiplier(playerLoc, config.getNeutralMinRange(), config);
        double falloffCurve = config.getNeutralFalloffCurve();
        double volumeThresholdDb = config.getNeutralVolumeThresholdDb();
        DetectionResult detection = DetectionService.calculate(
                distance, minRange, maxRange, falloffCurve, decibels, volumeThresholdDb
        );

        if (!detection.canAttemptDetection() || !RandomProvider.passes(detection.getChance())) {
            return;
        }

        // Apply reaction multiplier for special mobs (e.g., babies)
        double reactionChance = config.getNeutralReactionChance() * MobCondition.getReactionMultiplier(mob);
        if (!RandomProvider.passes(reactionChance)) {
            return;
        }

        VoiceMobReactionContext context = callMobReactionHooks(
                player, mob, MobReactionType.NEUTRAL_LOOK, detection, decibels, playerLoc
        );
        if (context == null || !isLocalReactionPair(player, mob, playerLoc)) {
            return;
        }

        // Set cooldown to prevent immediate re-reaction
        setReactionCooldown(mob);

        // Leave vanilla pathfinding and anger alone for neutral mobs.
        if (config.shouldNeutralLookAtPlayer() && mob.getTarget() == null && MobCondition.canLookAt(mob)) {
            makeMobLookAt(mob, playerLoc);
        }

        // Debug logging
        if (config.isDetectionLoggingEnabled()) {
            plugin.getLogger().info(String.format(
                    "Neutral %s looked | %s",
                    mob.getType(),
                    detection.getDebugInfo()
            ));
        }
    }

    /**
     * Processes peaceful mob behavior (look at player, flee from loud noise, follow when sneaking).
     */
    private void processPeacefulMob(Mob mob, Player player, Location playerLoc, boolean isSneaking, double decibels,
                                    ConfigManager.ConfigSnapshot config) {

        if (!config.isPeacefulMobsEnabled()) {
            return;
        }

        if (config.isPeacefulBlacklisted(mob.getType())) {
            return;
        }

        double distance = mob.getLocation().distance(playerLoc);
        double maxRange = applyRangeMultiplier(playerLoc, config.getPeacefulMaxRange(), config);
        double minRange = applyRangeMultiplier(playerLoc, config.getPeacefulMinRange(), config);
        double falloffCurve = config.getPeacefulFalloffCurve();
        double volumeThresholdDb = config.getPeacefulVolumeThresholdDb();
        DetectionResult detection = DetectionService.calculate(
                distance, minRange, maxRange, falloffCurve, decibels, volumeThresholdDb
        );

        if (!detection.canAttemptDetection() || !RandomProvider.passes(detection.getChance())) {
            return;
        }

        // Apply reaction multiplier for special mobs (e.g., babies)
        double reactionChance = config.getPeacefulReactionChance() * MobCondition.getReactionMultiplier(mob);
        if (!RandomProvider.passes(reactionChance)) {
            return;
        }

        // Check if mob should flee from loud noise (flee overrides cooldown)
        if (config.isFleeEnabled() && decibels > config.getFleeVolumeDb() &&
                !mob.hasMetadata(FLEE_META_KEY) && MobCondition.canFlee(mob)) {
            VoiceMobReactionContext context = callMobReactionHooks(
                    player, mob, MobReactionType.PEACEFUL_FLEE, detection, decibels, playerLoc
            );
            if (context == null || !isLocalReactionPair(player, mob, playerLoc)) {
                return;
            }

            setReactionCooldown(mob);
            makeMobFlee(mob, player, playerLoc, config);

            if (!isLocalReactionPair(player, mob, playerLoc)) {
                return;
            }

            if (config.isPeacefulLoggingEnabled()) {
                plugin.getLogger().info(String.format(
                        "Peaceful %s fleeing | dB: %.1f | Distance: %.1f",
                        mob.getType(), decibels, distance
                ));
            }
            return;
        }

        // Check reaction cooldown for normal behaviors (look/follow)
        boolean onCooldown = isOnReactionCooldown(mob, config.getPeacefulReactionCooldownMs());

        // Always track eye contact if player is looking at mob (even on cooldown)
        if (config.shouldPeacefulLookAtPlayer() && isPlayerLookingAtMob(player, mob, config.getEyeContactRange())) {
            recordEyeContact(mob, player);
        }

        // Skip other reactions if on cooldown
        if (onCooldown) {
            return;
        }

        // Set cooldown for this reaction
        setReactionCooldown(mob);

        // Make mob look at player with duration (only if can look)
        if (config.shouldPeacefulLookAtPlayer() && MobCondition.canLookAt(mob)) {
            VoiceMobReactionContext lookContext = callMobReactionHooks(
                    player, mob, MobReactionType.PEACEFUL_LOOK, detection, decibels, playerLoc
            );
            if (lookContext != null && isLocalReactionPair(player, mob, playerLoc)) {
                makeMobLookAtWithDuration(mob, playerLoc, config.getPeacefulLookDurationTicks());
            }
        }

        if (!isLocalReactionPair(player, mob, playerLoc)) {
            return;
        }

        // If sneaking: check eye contact requirement and make mob follow (only if can follow)
        if (isSneaking && config.isFollowWhenSneakingEnabled() && MobCondition.canFollow(mob)) {
            if (config.requiresEyeContact()) {
                if (hasRecentEyeContact(mob, player, config)) {
                    startFollowingIfAllowed(mob, player, detection, decibels, playerLoc);
                }
            } else {
                startFollowingIfAllowed(mob, player, detection, decibels, playerLoc);
            }
        }

        // Debug logging
        if (config.isPeacefulLoggingEnabled()) {
            String action = isSneaking ? "following" : "looked";
            plugin.getLogger().info(String.format(
                    "Peaceful %s %s | %s",
                    mob.getType(),
                    action,
                    detection.getDebugInfo()
            ));
        }
    }

    /**
     * Makes a mob flee from the player.
     */
    private void makeMobFlee(Mob mob, Player player, Location playerLoc,
                             ConfigManager.ConfigSnapshot config) {
        mob.setMetadata(FLEE_META_KEY, new FixedMetadataValue(plugin, true));

        Location mobLoc = mob.getLocation();

        org.bukkit.util.Vector direction = mobLoc.toVector().subtract(playerLoc.toVector()).normalize();
        Location fleeTarget = mobLoc.clone().add(direction.multiply(config.getFleeDistance()));

        mob.getPathfinder().moveTo(fleeTarget);

        int fleeDurationTicks = config.getFleeDurationTicks();
        mob.getScheduler().runDelayed(plugin, task -> {
            if (mob.isValid()) {
                mob.removeMetadata(FLEE_META_KEY, plugin);
                mob.getPathfinder().stopPathfinding();
            }
        }, null, Math.max(1L, fleeDurationTicks));
    }

    /**
     * Calls registered integration hooks for a mob reaction.
     *
     * @return the context when allowed, or null when cancelled
     */
    private VoiceMobReactionContext callMobReactionHooks(Player player, Mob mob, MobReactionType reactionType,
                                                        DetectionResult detection, double decibels,
                                                        Location expectedPlayerLocation) {
        if (!isLocalReactionPair(player, mob, expectedPlayerLocation)) {
            return null;
        }
        VoiceMobReactionContext context = new VoiceMobReactionContext(
                player, mob, reactionType, detection.getDistance(), detection.getChance(), decibels
        );
        plugin.getApi().callMobReactionHooks(context);
        return context.isCancelled() || !isLocalReactionPair(player, mob, expectedPlayerLocation) ? null : context;
    }

    /**
     * Starts mob following only if integration hooks allow it.
     */
    private void startFollowingIfAllowed(Mob mob, Player player, DetectionResult detection, double decibels,
                                         Location expectedPlayerLocation) {
        VoiceMobReactionContext context = callMobReactionHooks(
                player, mob, MobReactionType.PEACEFUL_FOLLOW, detection, decibels, expectedPlayerLocation
        );
        if (context != null && isLocalReactionPair(player, mob, expectedPlayerLocation)) {
            startFollowing(mob, player);
        }
    }

    /**
     * Checks if player is looking at a mob within range.
     */
    private boolean isPlayerLookingAtMob(Player player, Mob mob, double range) {
        Location playerEye = player.getEyeLocation();
        Location mobLoc = mob.getLocation().add(0, mob.getHeight() / 2, 0);

        double distance = playerEye.distance(mobLoc);
        if (distance > range) {
            return false;
        }

        org.bukkit.util.Vector toMob = mobLoc.toVector().subtract(playerEye.toVector()).normalize();
        org.bukkit.util.Vector playerDirection = playerEye.getDirection();

        double dotProduct = toMob.dot(playerDirection);
        return dotProduct > 0.7;
    }

    /**
     * Records eye contact between player and mob.
     */
    private void recordEyeContact(Mob mob, Player player) {
        mob.setMetadata(EYE_CONTACT_META_KEY, new FixedMetadataValue(plugin, player.getUniqueId().toString()));
        mob.setMetadata(EYE_CONTACT_TIME_KEY, new FixedMetadataValue(plugin, System.currentTimeMillis()));
    }

    /**
     * Checks if player has recent eye contact with mob.
     */
    private boolean hasRecentEyeContact(Mob mob, Player player, ConfigManager.ConfigSnapshot config) {
        if (!mob.hasMetadata(EYE_CONTACT_META_KEY)) {
            return false;
        }

        String contactedPlayer = mob.getMetadata(EYE_CONTACT_META_KEY).get(0).asString();
        if (!contactedPlayer.equals(player.getUniqueId().toString())) {
            return false;
        }

        if (!mob.hasMetadata(EYE_CONTACT_TIME_KEY)) {
            return false;
        }

        long contactTime = mob.getMetadata(EYE_CONTACT_TIME_KEY).get(0).asLong();
        long currentTime = System.currentTimeMillis();
        long memoryDurationMs = config.getEyeContactMemoryMs();

        return (currentTime - contactTime) < memoryDurationMs;
    }

    /**
     * Makes a mob look at a location.
     */
    private void makeMobLookAt(Mob mob, Location target) {
        Location mobLoc = mob.getLocation();
        mobLoc.setDirection(target.toVector().subtract(mobLoc.toVector()));
        mob.setRotation(mobLoc.getYaw(), mobLoc.getPitch());
        mob.lookAt(target, 180, 180);
    }

    /**
     * Starts mob following player (only if mob can follow).
     */
    private void startFollowing(Mob mob, Player player) {
        UUID mobId = mob.getUniqueId();
        if (followingMobs.put(mobId, new Follow(player, System.currentTimeMillis())) == null) {
            var task = mob.getScheduler().runAtFixedRate(plugin, scheduled -> {
                Follow follow = followingMobs.get(mobId);
                ConfigManager config = plugin.getConfigManager();
                if (follow == null || System.currentTimeMillis() - follow.startTime() > config.getFollowDuration() * 1000L ||
                        !isLocalPlayer(mob, follow.player()) || !MobCondition.canFollow(mob) ||
                        mob.getLocation().distance(follow.player().getLocation()) > config.getFollowMaxDistance()) {
                    followingMobs.remove(mobId);
                    reactionCooldowns.remove(mobId);
                    mob.removeMetadata(FOLLOW_META_KEY, plugin);
                    mob.removeMetadata(FOLLOW_PLAYER_KEY, plugin);
                    mob.getPathfinder().stopPathfinding();
                    scheduled.cancel();
                    return;
                }

                mob.getPathfinder().moveTo(follow.player().getLocation());
            }, () -> followingMobs.remove(mobId), 20L, 20L);
            if (task == null) {
                followingMobs.remove(mobId);
                return;
            }
        }

        mob.setMetadata(FOLLOW_META_KEY, new FixedMetadataValue(plugin, true));
        mob.setMetadata(FOLLOW_PLAYER_KEY, new FixedMetadataValue(plugin, player.getUniqueId().toString()));
    }

    /**
     * Updates hostile mobs investigating invisible players by last heard location.
     */
    private boolean updateHostileInvestigation(Mob mob, HostileInvestigation investigation) {
        if (investigation == null || !Bukkit.isOwnedByCurrentRegion(mob) || !mob.isValid()) {
            return true;
        }

        ConfigManager config = plugin.getConfigManager();
        Player player = investigation.player;
        Location heardLocation = investigation.heardLocation;
        long timeoutMs = config.getInvisiblePlayerInvestigationTimeout() * 1000L;
        double movementTolerance = config.getInvisiblePlayerMovementTolerance();
        if (System.currentTimeMillis() - investigation.startTime > timeoutMs || !isLocalPlayer(mob, player) ||
                !Bukkit.isOwnedByCurrentRegion(heardLocation) || !isInvisible(player) ||
                InvestigationMath.hasMovedBeyondTolerance(player.getLocation().distanceSquared(heardLocation),
                        movementTolerance)) {
            clearInvestigationTarget(mob, player);
            return true;
        }

        mob.getPathfinder().moveTo(heardLocation);

        if (config.shouldInvisiblePlayerAttackIfStillThere() && !investigation.targetedPlayer &&
                !InvestigationMath.hasMovedBeyondTolerance(mob.getLocation().distanceSquared(heardLocation),
                        INVESTIGATION_ARRIVAL_DISTANCE)) {
            mob.setTarget(player);
            if (!isLocalPlayer(mob, player) || !Bukkit.isOwnedByCurrentRegion(heardLocation)) {
                return true;
            }
            investigation.targetedPlayer = true;
            if (config.isDetectionLoggingEnabled()) {
                plugin.getLogger().info("Hostile " + mob.getType() + " attacked invisible player still at last heard location");
            }
        }
        return false;
    }

    private boolean isLocalPlayer(Mob mob, Player player) {
        return Bukkit.isOwnedByCurrentRegion(mob) && Bukkit.isOwnedByCurrentRegion(player) &&
                mob.isValid() && player.isOnline() && player.isValid() && mob.getWorld() == player.getWorld();
    }

    /**
     * Clears a target assigned by invisible-player investigation.
     */
    private void clearInvestigationTarget(Mob mob, Player player) {
        if (mob.getTarget() != null && mob.getTarget().equals(player)) {
            mob.setTarget(null);
        }
    }

    private record Follow(Player player, long startTime) {}

    /**
     * State for hostile mobs investigating invisible players.
     */
    private static final class HostileInvestigation {
        private final Player player;
        private final Location heardLocation;
        private final long startTime;
        private final long requestOrder;
        private boolean targetedPlayer;

        private HostileInvestigation(Player player, Location heardLocation, long startTime, long requestOrder) {
            this.player = player;
            this.heardLocation = heardLocation;
            this.startTime = startTime;
            this.requestOrder = requestOrder;
        }

    }
}
