package org.woolinc.c2w.utils.di;

/** Resolves dependencies that have been explicitly registered in the container. */
public interface Resolver {

    <T> T get(Class<T> type);

    /** Returns whether this resolver can provide the requested type without constructing it. */
    boolean canResolve(Class<?> type);
}
