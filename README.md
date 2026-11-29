# Simple Voice Mechanics

Realistic mob reactions to voice in Minecraft. Uses Simple Voice Chat for dynamic audio detection with volume and distance-based behavior.

## Features

- **Real-time Audio Analysis**: Opus decoding with dB calculation
- **Dynamic Range**: Louder voices heard from further away (40%-220% of base range)
- **Environmental Modifiers**: Biome & time-based acoustics (caves echo, forests dampen, night = more sensitive)
- **Mob Group Alerts**: Hostile mobs call reinforcements (zombies summon hordes, wolves hunt in packs)
- **Natural Behavior**: Probabilistic reactions, cooldowns, eye contact system
- **4 Mob Categories**: Hostile (attack), Neutral (look), Peaceful (look/flee/follow), Warden (anger system)
- **Sculk Sensors**: GameEvent-based activation on loud voices

### Mob Behavior

| Category | Reaction | Threshold | Special Features |
|----------|----------|-----------|------------------|
| **Hostile** | Attack | -40 dB | Target player, **alert nearby allies (NEW)** |
| **Neutral** | Turn toward the speaker | -35 dB | 60% reaction chance |
| **Peaceful** | Look (10s) | -30 dB | Flee at >-20 dB, Follow when sneaking + eye contact |
| **Warden** | Anger +15-60 | -20 dB | Volume & distance dependent |
| **Sculk** | Activate | -20 dB | Only on loud voices |

**Peaceful Mobs Details:**
- Normal speaking: Look at player
- Loud speaking (>-20 dB): Flee 3 blocks away
- Sneaking + Speaking + Eye contact: Follow for 60s

### Environmental Effects

| Environment | Range Modifier | Sensitivity | Example |
|-------------|---------------|-------------|---------|
| **Cave + Night** | ~2.0x | -13 dB | **VERY DANGEROUS** - Mobs hear whispers from far away |
| **Forest + Day** | 0.75x | +3 dB | Safer - Vegetation dampens sound |
| **Nether** | 1.3x | Normal | Sound carries in open spaces |
| **Mountain + Night** | 1.56x | -8 dB | Sound echoes across peaks |

**Mob Group Alerts:**
- Zombies: Call 5 allies within 16 blocks → Horde attack
- Wolves: Alert pack within 20 blocks → Coordinated hunt
- Piglins: Summon group within 18 blocks → Group combat

## Requirements

- Folia 26.3 (build 28)
- Java 25
- [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) 2.6.25 (Bukkit plugin)

Voice reactions only consider loaded chunks owned by the speaker's Folia region.
Neutral mobs, including endermen, can turn toward a voice without changing their target or path.
If you copy a 1.4.0 `config.yml`, remove `ENDERMAN` from `mob-hearing.neutral-mobs.blacklist` to enable the turn reaction. The config loader preserves existing blacklist entries.

## Installation

1. Install Simple Voice Chat
2. Place SimpleVoiceMechanics JAR in `plugins/` folder
3. Restart server
4. Adjust `plugins/SimpleVoiceMechanics/config.yml` as needed

## Configuration

### Global Settings
```yaml
detection:
  max-range: 16.0
  min-range: 2.0
  falloff-curve: 1.0        # 0.5-2.0 (0.5=linear, 2.0=steep)
```

### Environmental Modifiers
```yaml
environmental-modifiers:
  biome-modifiers:
    enabled: true           # Caves echo, forests dampen
  time-modifiers:
    enabled: true           # Night = 30% more range, 8 dB more sensitive
```

### Mob Group Alerts
```yaml
mob-hearing:
  hostile-mobs:
    group-alert:
      enabled: true
      max-alerts: 5         # Max mobs to summon per detection
      ranges:
        zombie: 16.0        # Horde radius
        wolf: 20.0          # Pack radius
        piglin: 18.0        # Group radius
```

### Per-Category Settings
```yaml
peaceful-mobs:
  enabled: true
  volume-threshold-db: -30.0
  max-range: 8.0
  natural-behavior:
    reaction-chance: 0.7    # 70% reaction probability
    look-duration: 10       # Look duration in seconds
    reaction-cooldown: 3    # Cooldown between reactions
  flee-behavior:
    enabled: true
    flee-volume-db: -20.0
    flee-distance: 3.0
    flee-duration: 3
  follow-when-sneaking:
    enabled: true
    require-eye-contact: true
    eye-contact-range: 4.0
    eye-contact-memory: 5
    duration: 60
    max-distance: 12.0
  blacklist: []             # Exclude EntityTypes
```

### Volume Scale (dB)

- **-60 dB**: Whispering
- **-40 dB**: Normal speaking (Default Hostile)
- **-30 dB**: Quiet to normal (Default Peaceful)
- **-20 dB**: Loud speaking (Default Warden/Sculk)
- **-10 dB**: Shouting

## Commands

- `/voicelistener reload` - Reload config
- `/voicelistener toggle <hostile|neutral|peaceful|warden|sculk>` - Toggle category
- `/voicelistener status` - Show current config

**Aliases:** `/vl`, `/voicemechanics`

## Permissions

- `voicelistener.admin` (default: op)

## Preset Examples

### Stealth Server
```yaml
hostile-mobs:
  volume-threshold-db: -50.0  # Whispers detected
  max-range: 24.0
  falloff-curve: 0.8
environmental-modifiers:
  biome-modifiers:
    enabled: true             # Caves are extra dangerous
  time-modifiers:
    enabled: true             # Nights are terrifying
```

### Action Server
```yaml
hostile-mobs:
  volume-threshold-db: -25.0  # Only loud speaking
  max-range: 12.0
  falloff-curve: 1.5
  group-alert:
    enabled: true
    max-alerts: 8             # Larger mob groups!
```

### Warden Extreme Challenge
```yaml
warden:
  volume-threshold-db: -60.0  # Hears everything!
  max-range: 32.0
  falloff-curve: 0.5
```

### Hardcore Survival
```yaml
environmental-modifiers:
  biome-modifiers:
    enabled: true
  time-modifiers:
    enabled: true
mob-hearing:
  hostile-mobs:
    volume-threshold-db: -50.0
    group-alert:
      enabled: true
      max-alerts: 10          # Massive hordes!
```

## Gameplay Examples

**Cave Exploration at Night:**
- Biome: Cave (1.5x range, -5 dB)
- Time: Night (1.3x range, -8 dB)
- **Combined: ~2x range, -13 dB more sensitive**
- Result: Whispering attracts zombies from far away. 1 zombie calls 5 more → 6 zombies attack!

**Forest Stealth (Day):**
- Biome: Forest (0.75x range, +3 dB)
- Time: Day (normal)
- **Combined: 0.75x range**
- Result: Vegetation dampens sound. Normal speaking is safe.

**Nether Fortress:**
- Biome: Nether (1.3x range)
- Mobs: Piglins (18 block alert)
- Result: 1 Piglin hears you → alerts 5 nearby Piglins → coordinated group attack

## Debug Options

```yaml
debug:
  audio-logging: false
  range-logging: false
  detection-logging: false
  warden-logging: false
  sculk-logging: false
  peaceful-logging: false
  environmental-logging: false
  group-alert-logging: false
```

## Technical Details

**Detection Flow:**
1. Audio packet received → Decode Opus → Calculate dB
2. **NEW: Apply environmental modifiers (biome + time)**
3. Check category threshold → Calculate effective range
4. Probability-based detection → Natural behavior check
5. Execute action (Attack/Look/Flee/Follow)
6. **NEW: If hostile detected, alert nearby allies**

**Formulas:**
```
Effective Range = Config Range × Biome Mult × Time Mult × (1.0 + (dB - Threshold) / 25.0)
Capped: 0.5× to 2.5×

Detection Probability = (1 - normalized_distance)^falloff_curve
100% at ≤ min-range, 0% at ≥ max-range

Mob Alerts = Dynamic (1-5 based on distance, closer = more alerts)
```

## API Usage

```java
@EventHandler
public void onVoiceDetected(VoiceDetectedEvent event) {
    Player player = event.getPlayer();
    double decibels = event.getDecibels();
    // Custom logic
}

// Access config
ConfigManager config = plugin.getConfigManager();
double threshold = config.getHostileVolumeThresholdDb();
boolean biomeMods = config.isBiomeModifiersEnabled();

// New utility classes
Biome biome = location.getBlock().getBiome();
double rangeMultiplier = BiomeModifier.getRangeMultiplier(biome);
boolean isNight = TimeModifier.isNight(world);
boolean isSocial = MobGroupAlert.isSocialMob(EntityType.ZOMBIE);
```

## Developer API

Other plugins can integrate through the Bukkit service API:

```java
import de.tecca.simplevoicemechanics.api.HookPriority;
import de.tecca.simplevoicemechanics.api.MobReactionType;
import de.tecca.simplevoicemechanics.api.SimpleVoiceMechanicsApi;
import org.bukkit.Location;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

public final class RegionVoiceBridge extends JavaPlugin {

    private SimpleVoiceMechanicsApi voiceApi;

    @Override
    public void onEnable() {
        RegisteredServiceProvider<SimpleVoiceMechanicsApi> provider =
                getServer().getServicesManager().getRegistration(SimpleVoiceMechanicsApi.class);

        if (provider == null) {
            getLogger().warning("SimpleVoiceMechanics API is not available");
            return;
        }

        voiceApi = provider.getProvider();
        voiceApi.registerMobReactionHook(this, HookPriority.NORMAL, context -> {
            if (context.getReactionType() == MobReactionType.HOSTILE_TARGET
                    && isInProtectedRegion(context.getPlayer().getLocation())) {
                context.setCancelled(true);
            }
        });
    }

    @Override
    public void onDisable() {
        if (voiceApi != null) {
            voiceApi.unregisterHooks(this);
        }
    }

    private boolean isInProtectedRegion(Location location) {
        return false;
    }
}
```

Available service hooks:
- `registerDetectionHook` can cancel voice mechanics or adjust effective dB before normal processing.
- `registerMobReactionHook` can cancel specific mob reactions such as hostile targeting, invisible-player investigation, group alerts, fleeing, following, or Warden anger.
- `registerSculkActivationHook` can cancel individual sculk sensor activations.

Players with `voicelistener.bypass` do not trigger mob or sculk voice mechanics.
Folia can invoke hook callbacks concurrently on different region threads. Use Folia ownership checks for any additional game state a hook accesses. Fetch the current configuration manager again after a reload.

## Building

```bash
git clone https://github.com/skycubes-m/SimpleVoiceMechanics.git
cd SimpleVoiceMechanics
mvn clean package
```

## License

[MIT License](src/main/resources/META-INF/LICENSE). This port is based on [the upstream 1.4.0 source](https://github.com/F02K/SimpleVoiceMechanics/tree/956052d).

## Credits

- Audio calculation adapted from Simple Voice Chat (henkelmax)
- Original Simple Voice Mechanics by Tecca and contributors, built for Paper
- SimpleVoiceChat API
- Environmental acoustics inspired by real-world sound propagation
