package de.tecca.simplevoicemechanics.listener;

import de.tecca.simplevoicemechanics.SimpleVoiceMechanics;
import de.tecca.simplevoicemechanics.api.VoiceSculkActivationContext;
import de.tecca.simplevoicemechanics.event.VoiceDetectedEvent;
import de.tecca.simplevoicemechanics.manager.ConfigManager;
import de.tecca.simplevoicemechanics.service.DetectionResult;
import de.tecca.simplevoicemechanics.service.DetectionService;
import de.tecca.simplevoicemechanics.service.SculkVibrationMath;
import de.tecca.simplevoicemechanics.util.RangeCalculator;
import de.tecca.simplevoicemechanics.util.RandomProvider;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockReceiveGameEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles Sculk Sensor activation from voice detection.
 *
 * <p>Triggers Sculk Sensors (regular and calibrated) when players speak nearby.
 * Uses range-based detection with configurable min/max range and falloff curve.
 *
 * @author Tecca
 * @version 1.2.0
 */
public class SculkListener implements Listener {

    // FLAP has the same frequency as STEP, and is absent from the Warden's hearing tag.
    private static final GameEvent VOICE_VIBRATION = GameEvent.FLAP;

    private final SimpleVoiceMechanics plugin;

    /** Tracks last trigger time for each Sculk Sensor location */
    private final Map<Location, Long> lastTriggerTime = new ConcurrentHashMap<>();
    private final ThreadLocal<Set<Block>> voiceVibrationSensors = new ThreadLocal<>();

    public SculkListener(SimpleVoiceMechanics plugin) {
        this.plugin = plugin;
        startCooldownCleanupTask();
    }

    /**
     * Handles voice detection events for Sculk Sensor activation.
     */
    @EventHandler
    public void onVoiceDetected(VoiceDetectedEvent event) {
        if (event.isCancelled()) {
            return;
        }

        if (!plugin.getConfigManager().isSculkEnabled()) {
            logSculkEvent("ignored voice event because sculk hearing is disabled");
            return;
        }

        Player player = event.getPlayer();
        Location loc = event.getLocation().clone();
        World world = loc.getWorld();
        if (world == null || !Bukkit.isOwnedByCurrentRegion(player) || player.getWorld() != world
                || !Bukkit.isOwnedByCurrentRegion(loc)) {
            return;
        }

        // Only detect Survival/Adventure players
        if (!isValidGameMode(player)) {
            logSculkEvent("ignored voice event from " + player.getName() + " in " + player.getGameMode());
            return;
        }

        // The upstream STEP vibration was suppressed while sneaking.
        if (player.isSneaking()) {
            return;
        }
        double decibels = event.getDecibels();

        logSculkEvent(String.format(
                "processing voice event from %s at %.1f dB",
                player.getName(),
                decibels
        ));

        // Search for and activate nearby Sculk Sensors
        processSculkSensors(player, world, loc, decibels);
    }

    /**
     * Checks if the player is in a valid gamemode for detection.
     */
    private boolean isValidGameMode(Player player) {
        GameMode mode = player.getGameMode();
        return mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE;
    }

    /**
     * Processes all Sculk Sensors within range.
     */
    private void processSculkSensors(Player player, World world, Location loc, double decibels) {
        ConfigManager config = plugin.getConfigManager();
        double maxRange = config.getSculkMaxRange();
        double volumeThresholdDb = config.getSculkVolumeThresholdDb();
        if (decibels < volumeThresholdDb) {
            return;
        }

        // Calculate effective range based on volume
        double effectiveMaxRange = RangeCalculator.calculateEffectiveRange(maxRange, decibels, volumeThresholdDb);
        effectiveMaxRange = Math.min(effectiveMaxRange, config.getSculkMaxScanRadius());

        int searchRadius = (int) Math.ceil(Math.min(effectiveMaxRange, VOICE_VIBRATION.getRange() + 1.0));
        if (searchRadius <= 0) {
            logSculkEvent(String.format(
                    "scan skipped because effective sculk radius is %.2f blocks at %.1f dB",
                    effectiveMaxRange,
                    decibels
            ));
            return;
        }

        logSculkEvent(String.format(
                "scanning for sculk sensors within %d blocks at %.1f dB (threshold %.1f dB)",
                searchRadius,
                decibels,
                volumeThresholdDb
        ));

        int baseX = loc.getBlockX();
        int baseY = loc.getBlockY();
        int baseZ = loc.getBlockZ();
        int minYOffset = Math.max(-searchRadius, world.getMinHeight() - baseY);
        int maxYOffset = Math.min(searchRadius, world.getMaxHeight() - 1 - baseY);
        int sensorsFound = 0;
        Map<Block, DetectionResult> approvedSensors = new HashMap<>();

        // shortcut: search the speaker's region only, use per-region scans for cross-region hearing.
        for (int x = -searchRadius; x <= searchRadius; x++) {
            for (int z = -searchRadius; z <= searchRadius; z++) {
                int chunkX = (baseX + x) >> 4;
                int chunkZ = (baseZ + z) >> 4;
                if (!Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ) || !world.isChunkLoaded(chunkX, chunkZ)) {
                    continue;
                }
                for (int y = minYOffset; y <= maxYOffset; y++) {
                    Block block = world.getBlockAt(baseX + x, baseY + y, baseZ + z);

                    if (isSculkSensor(block)) {
                        sensorsFound++;
                        DetectionResult detection = detectSculkSensor(block, player, loc, decibels);
                        if (detection != null) {
                            approvedSensors.put(block, detection);
                        }
                    }
                }
            }
        }

        if (sensorsFound == 0) {
            logSculkEvent(String.format("no sculk sensors found within %d blocks", searchRadius));
        }
        if (!approvedSensors.isEmpty()) {
            triggerSculkSensors(world, player, loc, approvedSensors);
        }
    }

    /**
     * Checks if a block is a Sculk Sensor (regular or calibrated).
     */
    private boolean isSculkSensor(Block block) {
        Material type = block.getType();
        return type == Material.SCULK_SENSOR || type == Material.CALIBRATED_SCULK_SENSOR;
    }

    /**
     * Processes a single Sculk Sensor for potential activation.
     */
    private DetectionResult detectSculkSensor(Block block, Player player, Location voiceLoc, double decibels) {
        ConfigManager config = plugin.getConfigManager();
        Location sensorLoc = block.getLocation();

        double distance = sensorLoc.distance(voiceLoc);
        double maxRange = config.getSculkMaxRange();
        double minRange = config.getSculkMinRange();
        double falloffCurve = config.getSculkFalloffCurve();
        double volumeThresholdDb = config.getSculkVolumeThresholdDb();
        DetectionResult detection = DetectionService.calculate(
                distance, minRange, maxRange, falloffCurve, decibels, volumeThresholdDb
        );

        if (!detection.isThresholdPassed()) {
            logSculkRejection(block, detection, "below threshold");
            return null;
        }

        if (!detection.isWithinRange()) {
            logSculkRejection(block, detection, "out of range");
            return null;
        }

        if (isOnCooldown(sensorLoc)) {
            logSculkRejection(block, detection, "cooldown");
            return null;
        }

        if (!RandomProvider.passes(detection.getChance())) {
            logSculkRejection(block, detection, "chance miss");
            return null;
        }

        VoiceSculkActivationContext context = new VoiceSculkActivationContext(
                player, block, distance, detection.getChance(), decibels
        );
        plugin.getApi().callSculkActivationHooks(context);
        if (context.isCancelled()) {
            logSculkRejection(block, detection, "hook cancellation");
            return null;
        }

        if (context.getEffectiveDecibels() != decibels) {
            DetectionResult adjustedDetection = DetectionService.calculate(
                    distance, minRange, maxRange, falloffCurve,
                    context.getEffectiveDecibels(), volumeThresholdDb
            );
            if (!adjustedDetection.isThresholdPassed()) {
                logSculkRejection(block, adjustedDetection, "adjusted below threshold");
                return null;
            }
            if (!adjustedDetection.isWithinRange()) {
                logSculkRejection(block, adjustedDetection, "adjusted out of range");
                return null;
            }
            return adjustedDetection;
        }
        return detection;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockReceiveGameEvent(BlockReceiveGameEvent event) {
        Set<Block> approvedSensors = voiceVibrationSensors.get();
        if (approvedSensors != null && event.getEvent() == VOICE_VIBRATION
                && event.getEntity() == null && !approvedSensors.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /**
     * Checks if a sensor is currently on cooldown.
     */
    private boolean isOnCooldown(Location sensorLoc) {
        Long lastTrigger = lastTriggerTime.get(sensorLoc);
        if (lastTrigger == null) {
            return false;
        }

        long currentTime = System.currentTimeMillis();
        long cooldown = plugin.getConfigManager().getSculkCooldown();
        return (currentTime - lastTrigger) < cooldown;
    }

    /**
     * Triggers a single vanilla vibration for the sensors that passed detection.
     */
    private void triggerSculkSensors(World world, Player player, Location voiceLoc,
                                     Map<Block, DetectionResult> approvedSensors) {
        if (!Bukkit.isOwnedByCurrentRegion(player) || player.getWorld() != world) {
            return;
        }

        Set<Block> previous = voiceVibrationSensors.get();
        voiceVibrationSensors.set(approvedSensors.keySet());
        try {
            // Keep the vanilla sensor click without crediting the speaker as its source.
            world.sendGameEvent(null, VOICE_VIBRATION, voiceLoc.toVector());
        } finally {
            if (previous == null) {
                voiceVibrationSensors.remove();
            } else {
                voiceVibrationSensors.set(previous);
            }
        }

        long now = System.currentTimeMillis();
        for (Map.Entry<Block, DetectionResult> entry : approvedSensors.entrySet()) {
            Block block = entry.getKey();
            DetectionResult detection = entry.getValue();
            lastTriggerTime.put(block.getLocation(), now);
            spawnVibrationParticle(world, voiceLoc, block, detection.getDistance());
            logSculkEvent("Sculk " + block.getType() + " passed voice detection | " + detection.getDebugInfo());
        }
    }

    /**
     * Spawns the visible vibration travelling from the speaker to the sensor.
     */
    private void spawnVibrationParticle(World world, Location origin, Block sensorBlock, double distance) {
        ConfigManager config = plugin.getConfigManager();
        if (!config.isSculkVibrationParticleEnabled()) {
            return;
        }

        int arrivalTicks = SculkVibrationMath.calculateArrivalTicks(
                distance,
                config.getSculkVibrationMinArrivalTicks(),
                config.getSculkVibrationMaxArrivalTicks()
        );
        Vibration vibration = new Vibration(
                new Vibration.Destination.BlockDestination(sensorBlock),
                arrivalTicks
        );
        world.spawnParticle(Particle.VIBRATION, origin, 1, vibration);
    }

    /**
     * Logs why a sculk sensor did not activate when sculk debug logging is enabled.
     */
    private void logSculkRejection(Block block, DetectionResult detection, String reason) {
        if (!plugin.getConfigManager().isSculkLoggingEnabled()) {
            return;
        }

        plugin.getLogger().info(String.format(
                "Sculk %s ignored voice (%s) | %s",
                block.getType(),
                reason,
                detection.getDebugInfo()
        ));
    }

    /**
     * Logs sculk-level debug messages that are not tied to one sensor block.
     */
    private void logSculkEvent(String message) {
        if (!plugin.getConfigManager().isSculkLoggingEnabled()) {
            return;
        }

        plugin.getLogger().info("[Sculk Debug] " + message);
    }

    /**
     * Cleans up old cooldown entries to prevent memory leaks.
     */
    private void cleanupOldTriggers() {
        long currentTime = System.currentTimeMillis();
        long maxAge = plugin.getConfigManager().getSculkCooldown() * 10;

        lastTriggerTime.entrySet().removeIf(entry ->
                (currentTime - entry.getValue()) > maxAge
        );
    }

    /**
     * Periodically cleans up old sculk cooldown entries.
     */
    private void startCooldownCleanupTask() {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> cleanupOldTriggers(), 200L, 200L);
    }
}
