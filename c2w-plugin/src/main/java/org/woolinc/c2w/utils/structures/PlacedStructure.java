package org.woolinc.c2w.utils.structures;

import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Marker;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.woolinc.c2w.utils.Lazy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

public class PlacedStructure {

    private static NamespacedKey markerKey = new NamespacedKey("c2w", "map_marker");

    private final ManagedStructure structure;
    private final BoundingBox boundingBox;
    private final World world;

    private final Lazy<HashMap<String, List<Marker>>> markers;

    public PlacedStructure(ManagedStructure structure, BoundingBox boundingBox, World world){
        this.structure = structure;
        this.boundingBox = boundingBox;
        this.world = world;

        markers = new Lazy<>(this::getMarkers);
    }

    private HashMap<String, List<Marker>> getMarkers(){
        var entities = world.getNearbyEntities(boundingBox);
        var markers = entities.stream()
                .filter(Marker.class::isInstance)
                .map(Marker.class::cast)
                .toList();

        var mappedMarkers = new HashMap<String, List<Marker>>();

        for (var marker : markers){
            var name = marker.getPersistentDataContainer().get(markerKey, PersistentDataType.STRING);

            if (mappedMarkers.containsKey(name)){
                mappedMarkers.get(name).add(marker);
                continue;
            }

            var newList = new ArrayList<Marker>();
            newList.add(marker);
            mappedMarkers.put(name, newList);
        }

        return mappedMarkers;
    }


    public List<Marker> findNamedMarkers(String name){
        var markers = this.markers.getValue();

        return markers.getOrDefault(name, Collections.emptyList());
    }
}
