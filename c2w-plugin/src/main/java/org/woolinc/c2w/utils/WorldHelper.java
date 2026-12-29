package org.woolinc.c2w.utils;

import org.bukkit.*;
import org.bukkit.generator.ChunkGenerator;

import java.io.File;

public class WorldHelper {

    public static World createVoidWorld(String name){

        var world = Bukkit.getWorld(name);

        if (world == null){
            WorldCreator creator = new WorldCreator(name);
            creator.type(WorldType.FLAT);
            creator.generator(new VoidChunkGenerator());

            world = Bukkit.createWorld(creator);
        }
        else {
            removeWorld(world);
            world = createVoidWorld(name);
        }

        return world;
    }

    private static class VoidChunkGenerator extends ChunkGenerator {

    }

    private static void removeWorld(World world){
        if (world != null) {
            // Unload the world first
            boolean unloaded = Bukkit.unloadWorld(world, false);

            if (!unloaded) {
                return;
            }
        }

        assert world != null;

        if (!world.getName().startsWith("C2W")){
            return;
        }

        File worldFolder = new File(Bukkit.getWorldContainer(), world.getName());
        deleteDirectory(worldFolder);
    }

    private static boolean deleteDirectory(File directory) {
        if (!directory.exists()) {
            return true;
        }

        File[] files = directory.listFiles();

        if (files != null) {
            for (File file : files) {
                if (!deleteDirectory(file)) {
                    return false;
                }
            }
        }

        return directory.delete();
    }
}
