package org.woolinc.c2w.web;

/**
 * Supplies server information without exposing Bukkit types to the web module.
 * Bukkit-backed implementations must be called on the server thread; a web
 * request thread should consume a snapshot collected on that thread.
 */
public interface StatusProvider {

    ServerStatus getStatus();
}
