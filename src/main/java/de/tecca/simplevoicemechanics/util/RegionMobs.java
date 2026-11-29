package de.tecca.simplevoicemechanics.util;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.List;

public final class RegionMobs {
    private RegionMobs() {
    }

    public static List<Mob> nearby(Location origin, double range) {
        World world = origin.getWorld();
        if (world == null || !Double.isFinite(range) || range <= 0) {
            return List.of();
        }

        BoundingBox area = BoundingBox.of(origin, range, range, range);
        List<Mob> mobs = new ArrayList<>();
        // shortcut: search the speaker's region only. Cross-region reactions would need separate region scans and player snapshots.
        for (int x = chunk(area.getMinX()); x <= chunk(area.getMaxX()); x++) {
            for (int z = chunk(area.getMinZ()); z <= chunk(area.getMaxZ()); z++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, x, z) || !world.isChunkLoaded(x, z)) {
                    continue;
                }
                Chunk loadedChunk = world.getChunkAt(x, z);
                if (!loadedChunk.isEntitiesLoaded()) {
                    continue;
                }
                for (Entity entity : loadedChunk.getEntities()) {
                    if (entity instanceof Mob mob && Bukkit.isOwnedByCurrentRegion(mob) &&
                            mob.isValid() && area.overlaps(mob.getBoundingBox())) {
                        mobs.add(mob);
                    }
                }
            }
        }
        return mobs;
    }

    private static int chunk(double coordinate) {
        return (int) Math.floor(coordinate) >> 4;
    }
}
