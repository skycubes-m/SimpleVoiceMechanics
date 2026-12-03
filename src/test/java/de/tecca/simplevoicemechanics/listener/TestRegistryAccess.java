package de.tecca.simplevoicemechanics.listener;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.key.Key;
import org.bukkit.Color;
import org.bukkit.GameEvent;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.stream.Stream;

/** Supplies the narrow registry behavior needed to load Folia API registry-backed constants in tests. */
public final class TestRegistryAccess implements RegistryAccess {

    @Override
    @SuppressWarnings("removal")
    public <T extends Keyed> Registry<T> getRegistry(Class<T> type) {
        return registry(type);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Keyed> Registry<T> getRegistry(RegistryKey<T> key) {
        if (key.equals(RegistryKey.MOB_EFFECT)) {
            return (Registry<T>) (Registry<?>) registry(PotionEffectType.class);
        }
        if (key.equals(RegistryKey.GAME_EVENT)) {
            return (Registry<T>) (Registry<?>) registry(GameEvent.class);
        }
        return registry(null);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Keyed> Registry<T> registry(Class<? extends T> type) {
        return (Registry<T>) Proxy.newProxyInstance(
                Registry.class.getClassLoader(),
                new Class<?>[]{Registry.class},
                (proxy, method, arguments) -> {
                    Object[] args = arguments == null ? new Object[0] : arguments;
                    return switch (method.getName()) {
                        case "get", "getOrThrow" -> args.length > 0 && args[0] instanceof Key key
                                ? registryValue(type, key) : null;
                        case "stream", "keyStream" -> Stream.empty();
                        case "size" -> 0;
                        case "hasTag" -> false;
                        case "getTags" -> List.of();
                        case "getKey" -> args[0] instanceof Keyed keyed ? keyed.getKey() : null;
                        default -> defaultValue(method.getReturnType());
                    };
                });
    }

    private static Object registryValue(Class<?> type, Key key) {
        NamespacedKey namespacedKey = NamespacedKey.fromString(key.asString());
        if (type == PotionEffectType.class) {
            return new TestPotionEffectType(namespacedKey);
        }
        if (type == GameEvent.class) {
            return gameEvent(key);
        }
        return null;
    }

    private static GameEvent gameEvent(Key key) {
        NamespacedKey namespacedKey = NamespacedKey.fromString(key.asString());
        return new TestGameEvent(namespacedKey);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        return null;
    }

    private static final class TestGameEvent extends GameEvent {
        private final NamespacedKey key;

        private TestGameEvent(NamespacedKey key) {
            this.key = key;
        }

        @Override
        public NamespacedKey getKey() {
            return key;
        }

        @Override
        public int getRange() {
            return 16;
        }

        @Override
        public int getVibrationLevel() {
            return 1;
        }
    }

    @SuppressWarnings("removal")
    private static final class TestPotionEffectType extends PotionEffectType {
        private final NamespacedKey key;

        private TestPotionEffectType(NamespacedKey key) {
            this.key = key;
        }

        @Override
        public PotionEffect createEffect(int duration, int amplifier) {
            return new PotionEffect(this, duration, amplifier);
        }

        @Override
        public boolean isInstant() {
            return false;
        }

        @Override
        public PotionEffectTypeCategory getCategory() {
            return PotionEffectTypeCategory.NEUTRAL;
        }

        @Override
        public Color getColor() {
            return Color.WHITE;
        }

        @Override
        public double getDurationModifier() {
            return 1.0;
        }

        @Override
        public int getId() {
            return 1;
        }

        @Override
        public String getName() {
            return key.getKey().toUpperCase(java.util.Locale.ROOT);
        }

        @Override
        public NamespacedKey getKey() {
            return key;
        }

        @Override
        public String getTranslationKey() {
            return "effect." + key.getNamespace() + "." + key.getKey();
        }

        @Override
        public String translationKey() {
            return getTranslationKey();
        }

        @Override
        public java.util.Map<Attribute, AttributeModifier> getEffectAttributes() {
            return java.util.Map.of();
        }

        @Override
        public double getAttributeModifierAmount(Attribute attribute, int amplifier) {
            return 0.0;
        }

        @Override
        public Category getEffectCategory() {
            return Category.NEUTRAL;
        }
    }
}
