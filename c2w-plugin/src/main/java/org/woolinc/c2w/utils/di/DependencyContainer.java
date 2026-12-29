package org.woolinc.c2w.utils.di;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Lightweight, explicit dependency container for plugin-lifetime singletons and game-lifetime services.
 * The container itself is available as a built-in constructor dependency, so long-lived services can open
 * game scopes. Register all bindings before resolving services or opening a game scope.
 */
public final class DependencyContainer implements Resolver, AutoCloseable {
    private final Map<Class<?>, Function<Resolver, ?>> singletonFactories = new LinkedHashMap<>();
    private final Map<Class<?>, Function<Resolver, ?>> gameScopedFactories = new LinkedHashMap<>();
    private final Map<Class<?>, Object> singletons = new LinkedHashMap<>();
    private final Set<GameScope> activeGameScopes = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ThreadLocal<Deque<Class<?>>> resolutionPath = ThreadLocal.withInitial(ArrayDeque::new);

    private boolean frozen;
    private boolean closed;

    /**
     * Registers a lazily created singleton. The factory can resolve other singletons through its resolver.
     */
    public synchronized <T> DependencyContainer bindSingleton(
            Class<T> type,
            Function<Resolver, ? extends T> factory
    ) {
        ensureConfigurable(type);
        singletonFactories.put(type, Objects.requireNonNull(factory, "factory"));
        return this;
    }

    /**
     * Registers a lazily created singleton implementation using constructor injection.
     * Constructor arguments are resolved from singleton bindings and the built-in container dependency.
     */
    public <TService, TImplementation extends TService> DependencyContainer addSingleton(
            Class<TService> serviceType,
            Class<TImplementation> implementationType
    ) {
        validateImplementation(serviceType, implementationType);
        return bindSingleton(serviceType, resolver -> instantiate(serviceType, implementationType, resolver));
    }

    /** Registers a class as a singleton under its own type using constructor injection. */
    public <T> DependencyContainer addSingleton(Class<T> implementationType) {
        return addSingleton(implementationType, implementationType);
    }

    /** Registers an already-created singleton instance. */
    public synchronized <T> DependencyContainer bindInstance(Class<T> type, T instance) {
        ensureConfigurable(type);
        singletons.put(type, type.cast(Objects.requireNonNull(instance, "instance")));
        return this;
    }

    /**
     * Registers a lazily created service that is cached once in each game scope.
     * Its resolver can access both game-scoped services and singletons.
     */
    public synchronized <T> DependencyContainer bindGameScoped(
            Class<T> type,
            Function<Resolver, ? extends T> factory
    ) {
        ensureConfigurable(type);
        gameScopedFactories.put(type, Objects.requireNonNull(factory, "factory"));
        return this;
    }

    /**
     * Registers a lazily created per-game implementation using constructor injection.
     * Constructor arguments can resolve both game-scoped services and singletons.
     */
    public <TService, TImplementation extends TService> DependencyContainer addScoped(
            Class<TService> serviceType,
            Class<TImplementation> implementationType
    ) {
        validateImplementation(serviceType, implementationType);
        return bindGameScoped(serviceType, resolver -> instantiate(serviceType, implementationType, resolver));
    }

    /** Registers a class as per-game scoped under its own type using constructor injection. */
    public <T> DependencyContainer addScoped(Class<T> implementationType) {
        return addScoped(implementationType, implementationType);
    }

    /** Opens an empty scope for a new game or minigame run. */
    public synchronized GameScope openGameScope() {
        ensureOpen();
        frozen = true;
        GameScope scope = new GameScope(this, Map.copyOf(gameScopedFactories));
        activeGameScopes.add(scope);
        return scope;
    }

    /**
     * Resolves a singleton or this container itself. Game-scoped services must be requested from a {@link GameScope}.
     */
    @Override
    public synchronized <T> T get(Class<T> type) {
        Objects.requireNonNull(type, "type");
        ensureOpen();

        if (type == DependencyContainer.class) {
            frozen = true;
            return type.cast(this);
        }

        Object existing = singletons.get(type);
        if (existing != null) {
            frozen = true;
            return type.cast(existing);
        }

        Function<Resolver, ?> factory = singletonFactories.get(type);
        if (factory == null) {
            if (gameScopedFactories.containsKey(type)) {
                throw new DependencyResolutionException(type.getName()
                        + " is game-scoped; resolve it from a GameScope instead.");
            }
            throw new DependencyResolutionException("No dependency is registered for " + type.getName() + ".");
        }

        frozen = true;
        T instance = create(type, factory, this);
        singletons.put(type, instance);
        return instance;
    }

    /** Reports singleton registrations without instantiating them. */
    @Override
    public synchronized boolean canResolve(Class<?> type) {
        Objects.requireNonNull(type, "type");
        ensureOpen();
        return !type.isPrimitive()
                && (type == DependencyContainer.class
                        || singletons.containsKey(type)
                        || singletonFactories.containsKey(type));
    }

    synchronized void scopeClosed(GameScope scope) {
        activeGameScopes.remove(scope);
    }

    <T> T create(Class<T> type, Function<Resolver, ?> factory, Resolver resolver) {
        Deque<Class<?>> path = resolutionPath.get();
        if (path.contains(type)) {
            throw circularDependency(type, path);
        }

        path.addLast(type);
        try {
            Object instance = factory.apply(resolver);
            if (instance == null) {
                throw new DependencyResolutionException("Factory for " + type.getName() + " returned null.");
            }
            return type.cast(instance);
        } finally {
            path.removeLast();
            if (path.isEmpty()) {
                resolutionPath.remove();
            }
        }
    }

    @Override
    public void close() {
        List<GameScope> scopes;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            scopes = new ArrayList<>(activeGameScopes);
        }

        RuntimeException failure = null;
        for (GameScope scope : scopes) {
            try {
                scope.close();
            } catch (RuntimeException exception) {
                failure = appendFailure(failure, exception);
            }
        }

        List<Object> singletonInstances;
        synchronized (this) {
            singletonInstances = new ArrayList<>(singletons.values());
            singletons.clear();
            singletonFactories.clear();
            gameScopedFactories.clear();
            activeGameScopes.clear();
        }
        failure = closeInReverse(singletonInstances, "Failed to close singleton dependencies", failure);
        if (failure != null) {
            throw failure;
        }
    }

    private void ensureConfigurable(Class<?> type) {
        Objects.requireNonNull(type, "type");
        ensureOpen();
        if (type == DependencyContainer.class) {
            throw new IllegalStateException("DependencyContainer is provided automatically and cannot be bound.");
        }
        if (frozen) {
            throw new IllegalStateException("Dependency bindings are frozen after the first resolution or game scope.");
        }
        if (singletonFactories.containsKey(type)
                || gameScopedFactories.containsKey(type)
                || singletons.containsKey(type)) {
            throw new IllegalStateException("A dependency is already registered for " + type.getName() + ".");
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("The dependency container has been closed.");
        }
    }

    private static <TService, TImplementation extends TService> void validateImplementation(
            Class<TService> serviceType,
            Class<TImplementation> implementationType
    ) {
        Objects.requireNonNull(serviceType, "serviceType");
        Objects.requireNonNull(implementationType, "implementationType");
        if (!serviceType.isAssignableFrom(implementationType)) {
            throw new IllegalArgumentException(implementationType.getName()
                    + " does not implement or extend " + serviceType.getName() + ".");
        }
        if (!Modifier.isPublic(implementationType.getModifiers())) {
            throw new IllegalArgumentException("Constructor-injected implementation must be public: "
                    + implementationType.getName());
        }
    }

    private static <TService, TImplementation extends TService> TService instantiate(
            Class<TService> serviceType,
            Class<TImplementation> implementationType,
            Resolver resolver
    ) {
        Constructor<?> constructor = selectConstructor(implementationType, resolver);
        Class<?>[] parameterTypes = constructor.getParameterTypes();
        Object[] arguments = new Object[parameterTypes.length];
        for (int index = 0; index < parameterTypes.length; index++) {
            arguments[index] = resolver.get(parameterTypes[index]);
        }

        try {
            return serviceType.cast(constructor.newInstance(arguments));
        } catch (InstantiationException | IllegalAccessException exception) {
            throw new DependencyResolutionException("Could not construct " + implementationType.getName()
                    + ". Ensure it has an accessible public constructor.", exception);
        } catch (InvocationTargetException exception) {
            throw new DependencyResolutionException("Constructor for " + implementationType.getName()
                    + " threw an exception.", exception.getCause());
        }
    }

    private static Constructor<?> selectConstructor(Class<?> implementationType, Resolver resolver) {
        Constructor<?>[] constructors = implementationType.getConstructors();
        List<Constructor<?>> selected = new ArrayList<>();
        int selectedParameterCount = -1;

        for (Constructor<?> constructor : constructors) {
            Class<?>[] parameterTypes = constructor.getParameterTypes();
            boolean resolvable = true;
            for (Class<?> parameterType : parameterTypes) {
                if (!resolver.canResolve(parameterType)) {
                    resolvable = false;
                    break;
                }
            }
            if (!resolvable || parameterTypes.length < selectedParameterCount) {
                continue;
            }
            if (parameterTypes.length > selectedParameterCount) {
                selected.clear();
                selectedParameterCount = parameterTypes.length;
            }
            selected.add(constructor);
        }

        if (selected.isEmpty()) {
            throw new DependencyResolutionException("No public constructor for " + implementationType.getName()
                    + " has parameters registered in this scope. Register its dependencies or use a factory binding.");
        }
        if (selected.size() > 1) {
            throw new DependencyResolutionException("Ambiguous constructors for "
                    + implementationType.getName()
                    + "; register it with a factory binding to choose explicitly.");
        }
        return selected.getFirst();
    }

    private static DependencyResolutionException circularDependency(Class<?> type, Deque<Class<?>> path) {
        List<String> cycle = new ArrayList<>();
        boolean include = false;
        for (Class<?> current : path) {
            if (current == type) {
                include = true;
            }
            if (include) {
                cycle.add(current.getName());
            }
        }
        cycle.add(type.getName());
        return new DependencyResolutionException("Circular dependency: " + String.join(" -> ", cycle));
    }

    static RuntimeException closeInReverse(
            List<?> instances,
            String message,
            RuntimeException failure
    ) {
        for (int index = instances.size() - 1; index >= 0; index--) {
            Object instance = instances.get(index);
            if (!(instance instanceof AutoCloseable closeable)) {
                continue;
            }
            try {
                closeable.close();
            } catch (Exception exception) {
                failure = appendFailure(failure, new RuntimeException(message + ": "
                        + instance.getClass().getName(), exception));
            }
        }
        return failure;
    }

    private static RuntimeException appendFailure(RuntimeException failure, RuntimeException next) {
        if (failure == null) {
            return next;
        }
        failure.addSuppressed(next);
        return failure;
    }
}
