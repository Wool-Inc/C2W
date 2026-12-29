package org.woolinc.c2w.utils.structures;

import org.bukkit.Server;
import org.bukkit.structure.Structure;
import org.bukkit.structure.StructureManager;
import org.woolinc.c2w.C2W;

import java.io.FileNotFoundException;
import java.io.IOException;

public class StructureHelper {

    private final C2W plugin;
    private final StructureManager structureManager;

    public StructureHelper(C2W plugin, Server server){
        this.plugin = plugin;
        structureManager = server.getStructureManager();
    }

    public ManagedStructure loadStructure(String structureLocation) throws IOException {
        try (var structureStream = plugin.getResource(structureLocation)) {
            if (structureStream == null) {
                throw new FileNotFoundException("Bundled structure not found: " + structureLocation);
            }

            Structure structure = structureManager.loadStructure(structureStream);
            return new ManagedStructure(structure);
        }
    }
}
