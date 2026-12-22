package org.woolinc.c2w.utils.di;

/** Thrown when a dependency is missing, requested from the wrong scope, or cyclic. */
public final class DependencyResolutionException extends RuntimeException {

    public DependencyResolutionException(String message) {
        super(message);
    }

    public DependencyResolutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
