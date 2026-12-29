package org.woolinc.c2w.managers;

import org.bukkit.Location;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.woolinc.c2w.eventing.EventBus;
import org.woolinc.c2w.utils.WorldHelper;
import org.woolinc.c2w.utils.structures.ManagedStructure;
import org.woolinc.c2w.utils.structures.StructureHelper;

public class WorldManager {

    private final StructureHelper structureHelper;

    private Location activeSpawnPoint;

    public WorldManager(EventBus bus, StructureHelper structureHelper){
        this.structureHelper = structureHelper;

        initializeLobby();

        bus.registerMinecraftEventListener(PlayerJoinEvent.class, this::onPlayerJoin);
        bus.registerMinecraftEventListener(PlayerRespawnEvent.class, this::onPlayerRespawn);
    }

    private void initializeLobby(){
        var lobby = WorldHelper.createVoidWorld("C2W_Lobby");

        ManagedStructure lobbyStructure;

        try {
            lobbyStructure = structureHelper.loadStructure("structures/general/lobby.nbt");
        }
        catch (Exception _){
            return;
        }

        var placedStructure = lobbyStructure.place(new Location(lobby, 0, 64, 0), StructureRotation.NONE, Mirror.NONE);
        var spawnPointMarker = placedStructure.findNamedMarkers("spawnpoint").getFirst();
        if (spawnPointMarker == null)
            return;

        activeSpawnPoint = spawnPointMarker.getLocation();
    }

    private void onPlayerJoin(PlayerJoinEvent event){
        if (activeSpawnPoint == null)
            return;

        event.getPlayer().teleport(activeSpawnPoint);
    }

    private void onPlayerRespawn(PlayerRespawnEvent event){
        if (activeSpawnPoint == null)
            return;

        event.setRespawnLocation(activeSpawnPoint);
    }
}
