package de.tecca.simplevoicemechanics.listener;

import com.destroystokyo.paper.entity.Pathfinder;
import de.tecca.simplevoicemechanics.SimpleVoiceMechanics;
import de.tecca.simplevoicemechanics.api.HookPriority;
import de.tecca.simplevoicemechanics.api.MobReactionType;
import de.tecca.simplevoicemechanics.api.SimpleVoiceMechanicsApiImpl;
import de.tecca.simplevoicemechanics.event.VoiceDetectedEvent;
import de.tecca.simplevoicemechanics.manager.ConfigManager;
import de.tecca.simplevoicemechanics.manager.VoiceListenerConfigSnapshots;
import de.tecca.simplevoicemechanics.util.RandomProvider;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zombie;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class VoiceListenerDispatchTest {

    private static final FoliaRegionFixture FIXTURE = new FoliaRegionFixture();
    private final FoliaRegionFixture fixture = FIXTURE;

    @BeforeAll
    static void installServerFixture() {
        Bukkit.setServer(FIXTURE.server);
    }

    @BeforeEach
    void setUp() {
        fixture.reset();
        RandomProvider.setRandomSupplier(() -> 0.0);
    }

    @AfterEach
    void tearDown() {
        RandomProvider.reset();
    }

    @Test
    void mobAndSculkListenersUseEventSnapshotAfterConfigPublicationChanges() {
        ConfigManager.ConfigSnapshot eventGeneration = VoiceListenerConfigSnapshots.create(true, true);
        ConfigManager.ConfigSnapshot nextGeneration = VoiceListenerConfigSnapshots.create(false, false);
        ConfigManager.SnapshotReference currentConfig = new ConfigManager.SnapshotReference();
        currentConfig.publish(eventGeneration);
        AtomicInteger mobHooks = new AtomicInteger();
        AtomicInteger sculkHooks = new AtomicInteger();

        SimpleVoiceMechanics plugin = pluginWithConfig(currentConfig);
        plugin.getApi().registerMobReactionHook(hookOwner(), HookPriority.NORMAL, context -> {
            mobHooks.incrementAndGet();
            currentConfig.publish(nextGeneration);
        });
        plugin.getApi().registerSculkActivationHook(
                hookOwner(), HookPriority.NORMAL, context -> sculkHooks.incrementAndGet());
        RegisteredListeners listeners = registerListeners(plugin);
        VoiceDetectedEvent event = new VoiceDetectedEvent(
                fixture.player, fixture.playerLocation(), -20.0, eventGeneration);

        listeners.mobListener().onVoiceDetected(event);
        listeners.sculkListener().onVoiceDetected(event);

        assertEquals(fixture.playerLocation(), fixture.lookAtTarget);
        assertEquals(1, fixture.mobLookAtCalls);
        assertEquals(1, fixture.voiceVibrations);
        assertEquals(1, mobHooks.get());
        assertEquals(1, sculkHooks.get());
        assertSame(nextGeneration, currentConfig.get());
        assertSame(eventGeneration, event.captureConfigSnapshot(nextGeneration));
        assertFalse(currentConfig.get().isHostileMobsEnabled());
        assertFalse(currentConfig.get().isNeutralMobsEnabled());
        assertFalse(currentConfig.get().isSculkEnabled());
    }

    @Test
    void wrongOwnerEventPositionDoesNotReachMobMutation() {
        ConfigManager.ConfigSnapshot config = VoiceListenerConfigSnapshots.create(true, false);
        ConfigManager.SnapshotReference currentConfig = new ConfigManager.SnapshotReference();
        currentConfig.publish(config);
        SimpleVoiceMechanics plugin = pluginWithConfig(currentConfig);
        plugin.getApi().registerMobReactionHook(hookOwner(), HookPriority.NORMAL, context -> {
            throw new AssertionError("wrong-owner event must not invoke reaction hooks");
        });
        MobListener listener = registerListeners(plugin).mobListener();
        VoiceDetectedEvent event = new VoiceDetectedEvent(
                fixture.player, fixture.location(40.0, 1.0, 8.5), -20.0, config);

        listener.onVoiceDetected(event);

        assertFalse(Bukkit.isOwnedByCurrentRegion(event.getLocation()));
        assertEquals(0, fixture.mobLookAtCalls);
        assertNull(fixture.lookAtTarget);
    }

    @Test
    void hookMovingMobOutOfRegionPreventsTargetMutation() {
        ConfigManager.ConfigSnapshot config = VoiceListenerConfigSnapshots.create(true, false);
        ConfigManager.SnapshotReference currentConfig = new ConfigManager.SnapshotReference();
        currentConfig.publish(config);
        SimpleVoiceMechanics plugin = pluginWithConfig(currentConfig);
        plugin.getApi().registerMobReactionHook(
                hookOwner(), HookPriority.NORMAL, context -> fixture.moveMob(40.0, 1.0, 8.5));
        MobListener listener = registerListeners(plugin).mobListener();
        VoiceDetectedEvent event = new VoiceDetectedEvent(
                fixture.player, fixture.playerLocation(), -20.0, config);

        listener.onVoiceDetected(event);

        assertFalse(Bukkit.isOwnedByCurrentRegion(fixture.mob));
        assertEquals(0, fixture.mobLookAtCalls);
        assertNull(fixture.lookAtTarget);
    }

    @Test
    void invalidatingAlertOriginInInvestigationHookStopsCandidateAndLaterGroupWork() {
        ConfigManager.ConfigSnapshot config = VoiceListenerConfigSnapshots.createInvisibleGroupAlert();
        ConfigManager.SnapshotReference currentConfig = new ConfigManager.SnapshotReference();
        currentConfig.publish(config);
        SimpleVoiceMechanics plugin = pluginWithConfig(currentConfig);
        Zombie origin = fixture.createZombie(9.5, 1.0, 8.5, null);
        Zombie candidate = fixture.createZombie(14.5, 1.0, 8.5, fixture.player);
        Zombie laterCandidate = fixture.createZombie(16.5, 1.0, 8.5, fixture.player);
        fixture.setNearbyMobs(origin, candidate, laterCandidate);
        fixture.playerInvisible = true;
        AtomicInteger candidateInvestigationHooks = new AtomicInteger();
        AtomicInteger laterCandidateInvestigationHooks = new AtomicInteger();
        plugin.getApi().registerMobReactionHook(hookOwner(), HookPriority.NORMAL, context -> {
            if (context.getReactionType() != MobReactionType.HOSTILE_INVESTIGATE) {
                return;
            }
            if (context.getMob() == candidate) {
                candidateInvestigationHooks.incrementAndGet();
                fixture.moveMob(origin, 40.5, 1.0, 8.5);
            } else if (context.getMob() == laterCandidate) {
                laterCandidateInvestigationHooks.incrementAndGet();
            }
        });
        MobListener listener = registerListeners(plugin).mobListener();
        VoiceDetectedEvent event = new VoiceDetectedEvent(
                fixture.player, fixture.playerLocation(), -20.0, config);

        listener.onVoiceDetected(event);

        assertFalse(Bukkit.isOwnedByCurrentRegion(origin));
        assertEquals(1, candidateInvestigationHooks.get());
        assertEquals(0, laterCandidateInvestigationHooks.get());
        assertSame(fixture.player, candidate.getTarget());
        assertEquals(0, fixture.mobState(candidate).targetSetCalls);
        assertEquals(0, fixture.mobState(candidate).scheduleCalls);
        assertEquals(0, fixture.mobState(candidate).pathMoveCalls);
        assertSame(fixture.player, laterCandidate.getTarget());
        assertEquals(0, fixture.mobState(laterCandidate).targetSetCalls);
        assertEquals(0, fixture.mobState(laterCandidate).scheduleCalls);
        assertEquals(0, fixture.mobState(laterCandidate).pathMoveCalls);
    }

    @Test
    void nestedNewerVoiceWinsOverOuterInvestigationAndNextTickPath() {
        ConfigManager.ConfigSnapshot config = VoiceListenerConfigSnapshots.createInvisibleGroupAlert();
        ConfigManager.SnapshotReference currentConfig = new ConfigManager.SnapshotReference();
        currentConfig.publish(config);
        SimpleVoiceMechanics plugin = pluginWithConfig(currentConfig);
        Zombie mob = fixture.createZombie(9.5, 1.0, 8.5, null);
        fixture.setNearbyMobs(mob);
        fixture.playerInvisible = true;
        AtomicInteger olderSpeakerHooks = new AtomicInteger();
        AtomicInteger newerSpeakerHooks = new AtomicInteger();
        plugin.getApi().registerMobReactionHook(hookOwner(), HookPriority.NORMAL, context -> {
            if (context.getReactionType() != MobReactionType.HOSTILE_INVESTIGATE) {
                return;
            }
            if (context.getPlayer() == fixture.player) {
                olderSpeakerHooks.incrementAndGet();
                fixture.dispatchVoiceEvent(new VoiceDetectedEvent(
                        fixture.newerPlayer, fixture.newerPlayerLocation(), -20.0, config));
            } else if (context.getPlayer() == fixture.newerPlayer) {
                newerSpeakerHooks.incrementAndGet();
            }
        });
        registerListeners(plugin);

        fixture.dispatchVoiceEvent(new VoiceDetectedEvent(
                fixture.player, fixture.playerLocation(), -20.0, config));

        FoliaRegionFixture.MobState state = fixture.mobState(mob);
        assertEquals(1, olderSpeakerHooks.get());
        assertEquals(1, newerSpeakerHooks.get());
        assertEquals(1, state.scheduleCalls);
        assertEquals(1, state.pathMoveTargets.size());
        assertEquals(fixture.newerPlayerLocation(), state.pathMoveTargets.get(0));

        fixture.runInvestigationTick(mob);

        assertEquals(2, state.pathMoveTargets.size());
        assertEquals(fixture.newerPlayerLocation(), state.pathMoveTargets.get(1));
    }

    @Test
    void sequentialDistinctVoicesUpdateInvestigationAndNextTickToNewerSpeaker() {
        ConfigManager.ConfigSnapshot config = VoiceListenerConfigSnapshots.createInvisibleGroupAlert();
        ConfigManager.SnapshotReference currentConfig = new ConfigManager.SnapshotReference();
        currentConfig.publish(config);
        SimpleVoiceMechanics plugin = pluginWithConfig(currentConfig);
        Zombie mob = fixture.createZombie(9.5, 1.0, 8.5, null);
        fixture.setNearbyMobs(mob);
        fixture.playerInvisible = true;
        plugin.getApi().registerMobReactionHook(
                hookOwner(), HookPriority.NORMAL, context -> { });
        registerListeners(plugin);

        fixture.dispatchVoiceEvent(new VoiceDetectedEvent(
                fixture.player, fixture.playerLocation(), -20.0, config));
        fixture.dispatchVoiceEvent(new VoiceDetectedEvent(
                fixture.newerPlayer, fixture.newerPlayerLocation(), -20.0, config));

        FoliaRegionFixture.MobState state = fixture.mobState(mob);
        assertEquals(1, state.scheduleCalls);
        assertEquals(2, state.pathMoveTargets.size());
        assertEquals(fixture.playerLocation(), state.pathMoveTargets.get(0));
        assertEquals(fixture.newerPlayerLocation(), state.pathMoveTargets.get(1));

        fixture.runInvestigationTick(mob);

        assertEquals(3, state.pathMoveTargets.size());
        assertEquals(fixture.newerPlayerLocation(), state.pathMoveTargets.get(2));
    }

    private static final class FoliaRegionFixture {
        private final GlobalRegionScheduler scheduler = proxy(
                GlobalRegionScheduler.class, (proxy, method, args) -> defaultValue(method.getReturnType()));
        private final List<Listener> registeredListeners = new ArrayList<>();
        private final PluginManager pluginManager = proxy(PluginManager.class, this::invokePluginManager);
        private final Server server = proxy(Server.class, this::invokeServer);
        private final World world = proxy(World.class, this::invokeWorld);
        private final Chunk chunk = proxy(Chunk.class, this::invokeChunk);
        private final Player player = proxy(Player.class, this::invokePlayer);
        private final Player newerPlayer = proxy(Player.class, this::invokeNewerPlayer);
        private final Wolf mob = proxy(Wolf.class, this::invokeMob);
        private final Map<BlockPosition, Block> blocks = new ConcurrentHashMap<>();
        private final Map<Mob, MobState> testMobs = new IdentityHashMap<>();
        private final List<Entity> chunkEntities = new ArrayList<>();

        private double playerX = 8.5;
        private double playerY = 1.0;
        private double playerZ = 8.5;
        private double newerPlayerX = 13.5;
        private double newerPlayerY = 1.0;
        private double newerPlayerZ = 8.5;
        private boolean playerInvisible;
        private double mobX = 9.5;
        private double mobY = 1.0;
        private double mobZ = 8.5;
        private boolean mobValid = true;
        private Entity mobTarget;
        private Location lookAtTarget;
        private int mobLookAtCalls;
        private int voiceVibrations;
        private long nextMobId = 3L;

        private Object invokeServer(Object proxy, Method method, Object[] arguments) {
            if (method.getName().equals("getGlobalRegionScheduler")) {
                return scheduler;
            }
            if (method.getName().equals("getPluginManager")) {
                return pluginManager;
            }
            if (method.getName().equals("getLogger")) {
                return Logger.getLogger("FoliaRegionFixture");
            }
            if (method.getName().equals("getName")) {
                return "FoliaRegionFixture";
            }
            if (method.getName().equals("getBukkitVersion") || method.getName().equals("getVersion")) {
                return "26.3.test";
            }
            if (method.getName().equals("isOwnedByCurrentRegion")) {
                Object[] args = arguments == null ? new Object[0] : arguments;
                if (args.length == 1) {
                    Object subject = args[0];
                    if (subject instanceof Player) {
                        if (subject == newerPlayer) {
                            return isInCurrentRegion(newerPlayerX, newerPlayerZ);
                        }
                        return isInCurrentRegion(playerX, playerZ);
                    }
                    if (subject instanceof Wolf) {
                        return mobValid && isInCurrentRegion(mobX, mobZ);
                    }
                    if (subject instanceof Mob testMob) {
                        MobState state = testMobs.get(testMob);
                        return state != null && state.valid && isInCurrentRegion(state.x, state.z);
                    }
                    if (subject instanceof Location location) {
                        return location.getWorld() == world && isInCurrentRegion(location.getX(), location.getZ());
                    }
                    if (subject instanceof Block block) {
                        return block.getWorld() == world && isInCurrentRegion(block.getX(), block.getZ());
                    }
                }
                if (args.length == 3 && args[0] == world && args[1] instanceof Integer chunkX &&
                        args[2] instanceof Integer chunkZ) {
                    return chunkX == 0 && chunkZ == 0;
                }
            }
            return defaultValue(method.getReturnType());
        }

        private Object invokePluginManager(Object proxy, Method method, Object[] arguments) {
            if (method.getName().equals("registerEvents")) {
                registeredListeners.add((Listener) arguments[0]);
            } else if (method.getName().equals("callEvent") && arguments[0] instanceof VoiceDetectedEvent event) {
                for (Listener listener : List.copyOf(registeredListeners)) {
                    if (listener instanceof MobListener mobListener) {
                        mobListener.onVoiceDetected(event);
                    } else if (listener instanceof SculkListener sculkListener) {
                        sculkListener.onVoiceDetected(event);
                    }
                }
            }
            return defaultValue(method.getReturnType());
        }

        private Object invokeWorld(Object proxy, Method method, Object[] arguments) {
            Object[] args = arguments == null ? new Object[0] : arguments;
            return switch (method.getName()) {
                case "isChunkLoaded" -> (int) args[0] == 0 && (int) args[1] == 0;
                case "getChunkAt" -> chunk;
                case "getMinHeight" -> 0;
                case "getMaxHeight" -> 16;
                case "getBlockAt" -> blocks.computeIfAbsent(
                        new BlockPosition((int) args[0], (int) args[1], (int) args[2]), this::createBlock);
                case "sendGameEvent" -> {
                    if (args.length == 3 && args[1] == GameEvent.FLAP) {
                        voiceVibrations++;
                    }
                    yield null;
                }
                default -> defaultValue(method.getReturnType());
            };
        }

        private Object invokeChunk(Object proxy, Method method, Object[] arguments) {
            return switch (method.getName()) {
                case "isEntitiesLoaded" -> true;
                case "getEntities" -> chunkEntities.toArray(Entity[]::new);
                case "getX", "getZ" -> 0;
                default -> defaultValue(method.getReturnType());
            };
        }

        private Object invokePlayer(Object proxy, Method method, Object[] arguments) {
            return switch (method.getName()) {
                case "getWorld" -> world;
                case "getLocation" -> playerLocation();
                case "isOnline", "isValid" -> true;
                case "isSneaking" -> false;
                case "hasPotionEffect" -> playerInvisible && arguments[0] == PotionEffectType.INVISIBILITY;
                case "getGameMode" -> GameMode.SURVIVAL;
                case "getName" -> "speaker";
                case "getUniqueId" -> UUID.fromString("00000000-0000-0000-0000-000000000001");
                default -> defaultValue(method.getReturnType());
            };
        }

        private Object invokeNewerPlayer(Object proxy, Method method, Object[] arguments) {
            return switch (method.getName()) {
                case "getWorld" -> world;
                case "getLocation" -> newerPlayerLocation();
                case "isOnline", "isValid" -> true;
                case "isSneaking" -> false;
                case "hasPotionEffect" -> playerInvisible && arguments[0] == PotionEffectType.INVISIBILITY;
                case "getGameMode" -> GameMode.SURVIVAL;
                case "getName" -> "newer-speaker";
                case "getUniqueId" -> UUID.fromString("00000000-0000-0000-0000-000000000003");
                default -> defaultValue(method.getReturnType());
            };
        }

        private Object invokeMob(Object proxy, Method method, Object[] arguments) {
            return switch (method.getName()) {
                case "getWorld" -> world;
                case "getLocation" -> location(mobX, mobY, mobZ);
                case "getBoundingBox" -> BoundingBox.of(location(mobX, mobY, mobZ), 0.4, 0.9, 0.4);
                case "getType" -> EntityType.WOLF;
                case "getUniqueId" -> UUID.fromString("00000000-0000-0000-0000-000000000002");
                case "isValid" -> mobValid;
                case "isAdult" -> true;
                case "isBaby", "isLeashed", "isInsideVehicle" -> false;
                case "getTarget" -> mobTarget;
                case "setRotation" -> null;
                case "lookAt" -> {
                    lookAtTarget = (Location) arguments[0];
                    mobLookAtCalls++;
                    yield null;
                }
                case "setTarget" -> {
                    mobTarget = (Entity) arguments[0];
                    yield null;
                }
                default -> defaultValue(method.getReturnType());
            };
        }

        @SuppressWarnings("unchecked")
        private Zombie createZombie(double x, double y, double z, LivingEntity target) {
            MobState state = new MobState(
                    EntityType.ZOMBIE,
                    UUID.fromString(String.format("00000000-0000-0000-0000-%012d", nextMobId++)),
                    x, y, z, target
            );
            state.pathfinder = proxy(Pathfinder.class, (pathfinder, method, arguments) -> {
                if (method.getName().startsWith("moveTo")) {
                    state.pathMoveCalls++;
                    if (arguments[0] instanceof Location targetLocation) {
                        state.pathMoveTargets.add(targetLocation.clone());
                    }
                    return true;
                }
                return defaultValue(method.getReturnType());
            });
            state.scheduler = proxy(EntityScheduler.class, (schedulerProxy, method, arguments) -> {
                if (method.getName().equals("runAtFixedRate")) {
                    state.scheduleCalls++;
                    state.repeatingTask = (Consumer<ScheduledTask>) arguments[1];
                    state.scheduledTask = proxy(ScheduledTask.class,
                            (task, taskMethod, taskArguments) -> defaultValue(taskMethod.getReturnType()));
                    return state.scheduledTask;
                }
                return defaultValue(method.getReturnType());
            });
            Zombie zombie = proxy(Zombie.class,
                    (zombieProxy, method, arguments) -> invokeTestMob(state, method, arguments));
            testMobs.put(zombie, state);
            return zombie;
        }

        private Object invokeTestMob(MobState state, Method method, Object[] arguments) {
            return switch (method.getName()) {
                case "getWorld" -> world;
                case "getLocation" -> location(state.x, state.y, state.z);
                case "getBoundingBox" -> BoundingBox.of(location(state.x, state.y, state.z), 0.4, 0.9, 0.4);
                case "getType" -> state.type;
                case "getUniqueId" -> state.id;
                case "isValid" -> state.valid;
                case "isAdult" -> true;
                case "isBaby", "isLeashed", "isInsideVehicle" -> false;
                case "getTarget" -> state.target;
                case "setTarget" -> {
                    state.target = (LivingEntity) arguments[0];
                    state.targetSetCalls++;
                    yield null;
                }
                case "getScheduler" -> state.scheduler;
                case "getPathfinder" -> state.pathfinder;
                default -> defaultValue(method.getReturnType());
            };
        }

        private Block createBlock(BlockPosition position) {
            return proxy(Block.class, (proxy, method, arguments) -> switch (method.getName()) {
                case "getWorld" -> world;
                case "getX" -> position.x();
                case "getY" -> position.y();
                case "getZ" -> position.z();
                case "getType" -> position.equals(new BlockPosition(9, 1, 8))
                        ? Material.SCULK_SENSOR : Material.AIR;
                case "getLocation" -> location(position.x(), position.y(), position.z());
                default -> defaultValue(method.getReturnType());
            });
        }

        private boolean isInCurrentRegion(double x, double z) {
            return (int) Math.floor(x) >> 4 == 0 && (int) Math.floor(z) >> 4 == 0;
        }

        private Location playerLocation() {
            return location(playerX, playerY, playerZ);
        }

        private Location newerPlayerLocation() {
            return location(newerPlayerX, newerPlayerY, newerPlayerZ);
        }

        private Location location(double x, double y, double z) {
            return new Location(world, x, y, z);
        }

        private void moveMob(double x, double y, double z) {
            mobX = x;
            mobY = y;
            mobZ = z;
        }

        private void moveMob(Mob mob, double x, double y, double z) {
            MobState state = mobState(mob);
            state.x = x;
            state.y = y;
            state.z = z;
        }

        private MobState mobState(Mob mob) {
            MobState state = testMobs.get(mob);
            if (state == null) {
                throw new AssertionError("Unknown test mob");
            }
            return state;
        }

        private void runInvestigationTick(Mob mob) {
            MobState state = mobState(mob);
            if (state.repeatingTask == null) {
                throw new AssertionError("No investigation scheduler callback was registered");
            }
            state.repeatingTask.accept(state.scheduledTask);
        }

        private void setNearbyMobs(Mob... mobs) {
            chunkEntities.clear();
            chunkEntities.addAll(List.of(mobs));
        }

        private void dispatchVoiceEvent(VoiceDetectedEvent event) {
            Bukkit.getPluginManager().callEvent(event);
        }

        private void reset() {
            playerX = 8.5;
            playerY = 1.0;
            playerZ = 8.5;
            newerPlayerX = 13.5;
            newerPlayerY = 1.0;
            newerPlayerZ = 8.5;
            playerInvisible = false;
            mobX = 9.5;
            mobY = 1.0;
            mobZ = 8.5;
            mobValid = true;
            mobTarget = null;
            mobLookAtCalls = 0;
            lookAtTarget = null;
            voiceVibrations = 0;
            nextMobId = 3L;
            testMobs.clear();
            chunkEntities.clear();
            chunkEntities.add(mob);
            blocks.clear();
            registeredListeners.clear();
        }

        private static final class MobState {
            private final EntityType type;
            private final UUID id;
            private double x;
            private double y;
            private double z;
            private boolean valid = true;
            private LivingEntity target;
            private Pathfinder pathfinder;
            private EntityScheduler scheduler;
            private int targetSetCalls;
            private int scheduleCalls;
            private int pathMoveCalls;
            private final List<Location> pathMoveTargets = new ArrayList<>();
            private Consumer<ScheduledTask> repeatingTask;
            private ScheduledTask scheduledTask;

            private MobState(EntityType type, UUID id, double x, double y, double z, LivingEntity target) {
                this.type = type;
                this.id = id;
                this.x = x;
                this.y = y;
                this.z = z;
                this.target = target;
            }
        }
    }

    private record BlockPosition(int x, int y, int z) {
    }

    private static SimpleVoiceMechanics pluginWithConfig(ConfigManager.SnapshotReference configReference) {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field singletonField = unsafeClass.getDeclaredField("theUnsafe");
            singletonField.setAccessible(true);
            Object unsafe = singletonField.get(null);
            Object pluginObject = unsafeClass.getMethod("allocateInstance", Class.class)
                    .invoke(unsafe, SimpleVoiceMechanics.class);
            SimpleVoiceMechanics plugin = (SimpleVoiceMechanics) pluginObject;
            setPluginField(plugin, "configManager", configReference);
            setPluginField(plugin, "api", new SimpleVoiceMechanicsApiImpl(plugin));
            setField(plugin, JavaPlugin.class, "server", FIXTURE.server);
            setField(plugin, JavaPlugin.class, "logger", Logger.getLogger("SimpleVoiceMechanicsTest"));
            return plugin;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not create the plugin state fixture", exception);
        }
    }

    private static void setPluginField(SimpleVoiceMechanics plugin, String name, Object value)
            throws ReflectiveOperationException {
        setField(plugin, SimpleVoiceMechanics.class, name, value);
    }

    private static void setField(Object target, Class<?> declaringClass, String name, Object value)
            throws ReflectiveOperationException {
        Field field = declaringClass.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static RegisteredListeners registerListeners(SimpleVoiceMechanics plugin) {
        try {
            Method registerListeners = SimpleVoiceMechanics.class.getDeclaredMethod("registerListeners");
            registerListeners.setAccessible(true);
            registerListeners.invoke(plugin);
            MobListener mobListener = FIXTURE.registeredListeners.stream()
                    .filter(MobListener.class::isInstance)
                    .map(MobListener.class::cast)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Plugin bootstrap did not register MobListener"));
            SculkListener sculkListener = FIXTURE.registeredListeners.stream()
                    .filter(SculkListener.class::isInstance)
                    .map(SculkListener.class::cast)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Plugin bootstrap did not register SculkListener"));
            return new RegisteredListeners(mobListener, sculkListener);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not run the listener bootstrap fixture", exception);
        }
    }

    private record RegisteredListeners(MobListener mobListener, SculkListener sculkListener) {
    }

    private static Plugin hookOwner() {
        return proxy(Plugin.class, (proxy, method, arguments) -> defaultValue(method.getReturnType()));
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        InvocationHandler withIdentityObjectMethods = (instance, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> instance == arguments[0];
                    case "hashCode" -> System.identityHashCode(instance);
                    case "toString" -> type.getSimpleName() + " test fixture";
                    default -> null;
                };
            }
            return handler.invoke(instance, method, arguments);
        };
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[]{type}, withIdentityObjectMethods));
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0.0f;
        }
        if (type == double.class) {
            return 0.0d;
        }
        return null;
    }
}
