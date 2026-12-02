package de.tecca.simplevoicemechanics.manager;

import java.util.Objects;
import java.util.function.Supplier;

/** Serializes disk reloads, toggle writes, and snapshot publication without involving hot paths. */
public final class ConfigUpdateCoordinator {

    private final Object lock = new Object();

    public void runSerialized(Runnable action) {
        Objects.requireNonNull(action, "action");
        synchronized (lock) {
            action.run();
        }
    }

    public <T> T callSerialized(Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        synchronized (lock) {
            return action.get();
        }
    }
}
