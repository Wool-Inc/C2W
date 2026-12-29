package org.woolinc.c2w.managers;

import org.woolinc.c2w.utils.di.DependencyContainer;
import org.woolinc.c2w.utils.di.GameScope;

public class ServerManager {
    private final DependencyContainer dependencyContainer;
    private GameScope activeGameScope;

    public ServerManager(DependencyContainer dependencyContainer) {
        this.dependencyContainer = dependencyContainer;
    }

    public synchronized GameManager startGame() {
        if (activeGameScope != null) {
            throw new IllegalStateException("A game is already running.");
        }

        GameScope scope = dependencyContainer.openGameScope();
        try {
            GameManager gameManager = scope.get(GameManager.class);
            activeGameScope = scope;
            return gameManager;
        } catch (RuntimeException exception) {
            try {
                scope.close();
            } catch (RuntimeException closeException) {
                exception.addSuppressed(closeException);
            }
            throw exception;
        }
    }

    public synchronized void stopGame() {
        if (activeGameScope == null) {
            return;
        }

        GameScope scope = activeGameScope;
        activeGameScope = null;
        scope.close();
    }
}
