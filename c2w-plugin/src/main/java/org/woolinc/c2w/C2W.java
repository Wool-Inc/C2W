package org.woolinc.c2w;

import org.bukkit.Server;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.woolinc.c2w.eventing.EventBus;
import org.woolinc.c2w.managers.GameManager;
import org.woolinc.c2w.managers.ServerManager;
import org.woolinc.c2w.managers.MenuManager;
import org.woolinc.c2w.managers.WorldManager;
import org.woolinc.c2w.utils.structures.StructureHelper;
import org.woolinc.c2w.utils.di.DependencyContainer;
import org.woolinc.c2w.web.ServerStatus;
import org.woolinc.c2w.web.StatusProvider;

public final class C2W extends JavaPlugin implements StatusProvider {

    private DependencyContainer dependencyProvider;



    @Override
    public void onEnable() {
        dependencyProvider = new DependencyContainer()
                .bindInstance(C2W.class, this)
                .bindInstance(Server.class, getServer())
                .bindInstance(BukkitScheduler.class, getServer().getScheduler())
                .addSingleton(StructureHelper.class, StructureHelper.class)
                .addSingleton(ServerManager.class, ServerManager.class)
                .addSingleton(EventBus.class, EventBus.class)
                .addSingleton(MenuManager.class, MenuManager.class)
                .addSingleton(WorldManager.class, WorldManager.class)
                .addScoped(GameManager.class, GameManager.class);

        dependencyProvider.get(MenuManager.class);
        dependencyProvider.get(WorldManager.class);
    }

    @Override
    public void onDisable() {
        if (dependencyProvider != null) {
            dependencyProvider.close();
        }
    }

    /** Called on the Bukkit server thread to capture a status snapshot. */
    @Override
    public ServerStatus getStatus() {
        return new ServerStatus(
                getServer().getMotd(),
                getServer().getOnlinePlayers().size(),
                getServer().getMaxPlayers()
        );
    }
}
