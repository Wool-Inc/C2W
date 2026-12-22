package org.woolinc.c2w.utils.di;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Holds one game's scoped instances. Closing it releases those instances; a new scope starts with an empty cache.
 */
public final class GameScope implements Resolver, AutoCloseable {
    private final DependencyContainer container;
    private final Map<Class<?>, Function<Resolver, ?>> factories;
    private final Map<Class<?>, Object> instances = new LinkedHashMap<>();
    private boolean closed;

    GameScope(DependencyContainer container, Map<Class<?>, Function<Resolver, ?>> factories) {
        this.container = container;
        this.factories = factories;
    }

    /** Resolves and caches a game-scoped service, or delegates to the container for a singleton. */
    @Override
    public synchronized <T> T get(Class<T> type) {
        Objects.requireNonNull(type, "type");
        ensureOpen();

        Object existing = instances.get(type);
        if (existing != null) {
            return type.cast(existing);
        }

        Function<Resolver, ?> factory = factories.get(type);
        if (factory == null) {
            return container.get(type);
        }

        T instance = container.create(type, factory, this);
        instances.put(type, instance);
        return instance;
    }

    /** Reports game-scoped or singleton registrations without instantiating them. */
    @Override
    public synchronized boolean canResolve(Class<?> type) {
        Objects.requireNonNull(type, "type");
        ensureOpen();
        return !type.isPrimitive() && (factories.containsKey(type) || container.canResolve(type));
    }

    /** Number of game-scoped services currently instantiated in this scope. */
    public synchronized int instantiatedCount() {
        ensureOpen();
        return instances.size();
    }

    /** Closes instantiated AutoCloseable services in reverse creation order and clears this scope. */
    @Override
    public void close() {
        List<Object> created;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            created = new ArrayList<>(instances.values());
            instances.clear();
        }

        RuntimeException failure = DependencyContainer.closeInReverse(
                created, "Failed to close game-scoped dependency", null);
        container.scopeClosed(this);
        if (failure != null) {
            throw failure;
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("This game scope has been closed.");
        }
    }
}
