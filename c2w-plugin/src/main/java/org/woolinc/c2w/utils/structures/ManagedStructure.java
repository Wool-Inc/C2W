package org.woolinc.c2w.utils.structures;

import org.bukkit.Location;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;
import org.bukkit.util.BoundingBox;

import java.util.Random;

public record ManagedStructure(Structure structure) {

    public PlacedStructure place(Location location, StructureRotation rotation, Mirror mirror){
        structure.place(
                location,
                true,
                rotation,
                mirror,
                0,
                1.0f,
                new Random()
        );

        BlockVector size = structure.getSize();
        BoundingBox box = calculateBoundingBox(
                location,
                size,
                rotation,
                mirror
        );

        return new PlacedStructure(this, box, location.getWorld());
    }

    public static BoundingBox calculateBoundingBox(
            Location origin,
            BlockVector size,
            StructureRotation rotation,
            Mirror mirror
    ) {
        int sx = size.getBlockX();
        int sy = size.getBlockY();
        int sz = size.getBlockZ();

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;

        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        // Transform all 8 corners
        for (int x : new int[]{0, sx - 1}) {
            for (int y : new int[]{0, sy - 1}) {
                for (int z : new int[]{0, sz - 1}) {

                    int tx = x;
                    int tz = z;

                    // Mirror
                    switch (mirror) {
                        case LEFT_RIGHT -> tx = -tx;
                        case FRONT_BACK -> tz = -tz;
                    }

                    // Rotation
                    int rx = tx;
                    int rz = tz;

                    switch (rotation) {
                        case CLOCKWISE_90 -> {
                            rx = -tz;
                            rz = tx;
                        }
                        case CLOCKWISE_180 -> {
                            rx = -tx;
                            rz = -tz;
                        }
                        case COUNTERCLOCKWISE_90 -> {
                            rx = tz;
                            rz = -tx;
                        }
                    }

                    minX = Math.min(minX, rx);
                    minY = Math.min(minY, y);
                    minZ = Math.min(minZ, rz);

                    maxX = Math.max(maxX, rx);
                    maxY = Math.max(maxY, y);
                    maxZ = Math.max(maxZ, rz);
                }
            }
        }

        return new BoundingBox(
                origin.getBlockX() + minX,
                origin.getBlockY() + minY,
                origin.getBlockZ() + minZ,
                origin.getBlockX() + maxX + 1,
                origin.getBlockY() + maxY + 1,
                origin.getBlockZ() + maxZ + 1
        );
    }
}
