# C2W web module

This is a separate Java library module for HTTP and web-facing features. `StatusProvider` and `ServerStatus` are the boundary: the Bukkit plugin supplies server data, and web code can consume that data without importing Bukkit APIs. Capture Bukkit-backed data on the server thread, then let HTTP request threads read an immutable snapshot.

The `c2w-plugin` module depends on this artifact. Maven's reactor builds it first, and the plugin's shade step bundles its classes into the single JAR installed on the Minecraft server. This module does not start a server or expose an endpoint yet.
