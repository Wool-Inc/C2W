package org.woolinc.c2w.web;

/** Immutable server information that a web endpoint can expose. */
public record ServerStatus(String motd, int onlinePlayers, int maxPlayers) {
}
