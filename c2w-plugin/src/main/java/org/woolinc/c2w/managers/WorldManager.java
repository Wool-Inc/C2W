package org.woolinc.c2w.managers;

import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.event.player.PlayerJoinEvent;
import org.woolinc.c2w.eventing.EventBus;
import org.woolinc.c2w.worlds.ManagedWorld;

public class WorldManager {

    private final ManagedWorld lobby;

    public WorldManager(Server server, EventBus bus){

        var overworld = server.getWorld("world");
        server.unloadWorld(overworld, false);

        lobby = new ManagedWorld("Lobby");

        bus.registerMinecraftEventListener(PlayerJoinEvent.class, this::onPlayerJoin);
    }

    private void onPlayerJoin(PlayerJoinEvent event){
        event.getPlayer().teleport(new Location(lobby.getWorld(), 0, 65, 0));
    }
}
