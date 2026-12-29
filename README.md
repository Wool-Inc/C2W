# C2W

C2W is a Maven multi-module project. The root POM coordinates the modules; it is not itself a deployable plugin.

## Modules

- `c2w-plugin` (`org.woolinc:c2w`): the Bukkit/Spigot entry point and `plugin.yml`.
- `c2w-web` (`org.woolinc:c2w-web`): a plain Java library module for future HTTP functionality. The plugin depends on it and shades its classes into the plugin JAR, so install only the plugin JAR on the server.

Modules are separate Maven projects, like projects in a .NET solution. A module becomes part of the deployed plugin when `c2w-plugin` declares it as a dependency. The web module is currently a scaffold and does not start a server.

## Build

Use JDK 25 or newer for the Minecraft 26.3 API target.

```sh
mvn clean package
```

The deployable plugin is `c2w-plugin/target/c2w-0.1.jar`. To build only the plugin and the modules it needs:

```sh
mvn -pl c2w-plugin -am clean package
```

## Run a local server from IntelliJ

The project stays on Maven; Gradle is not required. IntelliJ has shared run configurations for **Run Paper Server**, **Run Spigot Server**, and **Debug Paper Server**. The normal server runs package the plugin, copy the fresh JAR into that server's `plugins` directory, then start the server in IntelliJ's Run console.

To debug plugin code, select **Debug Paper Server** and click IntelliJ's Debug button. It starts a debugger listener on `127.0.0.1:5005` alongside the Maven launch; the Paper JVM waits for IntelliJ to attach before starting. Use this compound configuration instead of clicking Debug on **Run Paper Server**, which debugs Maven. Stop any existing Paper run first because both configurations use the same server directory.

The server directories are `.dev-server/paper` and `.dev-server/spigot`, so their worlds and settings are kept separate and are not committed. Paper prefers a stable build for the version in the root POM's `minecraft.version` property. If that version has no stable build yet, the launcher uses its newest available beta or alpha build and prints a warning; use those preview builds only for local development. Spigot is built on first launch with its official BuildTools; Git must be installed and available on `PATH` for that option.

On the first server launch, Minecraft will write an `eula.txt` and stop until you read and accept the EULA. Set `eula=true` in that server's file only if you agree to it, then start the IntelliJ configuration again. The local server uses up to 2 GB of memory by default; set `C2W_SERVER_MAX_MEMORY` (for example, `3G` or `1536M`) to change the limit.

The same launchers can be started from a terminal:

```sh
mvn -Pdev-paper package -DskipTests
mvn -Pdev-spigot package -DskipTests
```

## Dependency injection and game scopes

The plugin's `org.woolinc.c2w.utils.di` package is a small DI container with no external library. Register a service and implementation class; the container resolves constructor parameter types from the current resolver.

```java
DependencyContainer dependencies = new DependencyContainer()
        .bindInstance(C2W.class, this)
        .addSingleton(IFileSystem.class, FileSystem.class)
        .addScoped(GameState.class)
        .addScoped(GameSession.class);

GameScope game = dependencies.openGameScope();
GameSession session = game.get(GameSession.class); // Created once in this scope.

game.close(); // Disposes this game's AutoCloseable services and clears the scope.
game = dependencies.openGameScope(); // A fresh session is created on its first get().

dependencies.close(); // Closes any remaining game scopes, then singleton services.
```

For example, the registered classes can have ordinary public constructors:

```java
public final class FileSystem implements IFileSystem {
    public FileSystem(C2W plugin) {
        // The container injects the C2W instance registered above.
    }
}

public final class GameSession {
    public GameSession(GameState state, IFileSystem fileSystem) {
        // The container injects a fresh GameState and the shared IFileSystem.
    }
}
```

Bindings are registered before the first resolution or scope is opened. Scopes and the container close `AutoCloseable` instances in reverse creation order; close scoped services on game reset and the container on plugin shutdown.

Constructor injection resolves the public constructor with the most parameters whose dependencies are registered. Equal-length viable constructors are treated as ambiguous; use a factory binding to select arguments yourself. Singleton constructors can access singleton services and the built-in `DependencyContainer`; scoped constructors can access both service lifetimes and the container. A singleton that owns game lifecycle can inject the container, call `openGameScope()`, resolve game services through `GameScope.get()`, and close the scope when the game ends. The container closes any scopes still open during plugin shutdown. Register values such as configuration objects with `bindInstance`.

## Adding a module

Create a directory with its own `pom.xml`, make the root POM its parent, and add the directory under `<modules>` in the root `pom.xml`. Add a normal dependency on that artifact to `c2w-plugin` if the plugin should use it; Maven will build it in reactor order and the shade step will include it in the deployable JAR. A separately installable Bukkit plugin needs its own plugin entry point and `plugin.yml` and is deployed as its own JAR.
