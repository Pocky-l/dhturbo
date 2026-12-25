package com.pockyl.dhturbo.world;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import com.pockyl.dhturbo.network.WorldgenInfoPayload;
import com.pockyl.dhturbo.surface.TerrainCheck;

import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** What the server we are connected to told us about its world generation; empty outside such a server. */
public final class ReceivedWorldgen {
    private static volatile WorldgenInfoPayload current;
    private static volatile Map<ResourceKey<Level>, TerrainCheck.Reference> samples = Map.of();

    private ReceivedWorldgen() {
    }

    public static void set(@Nullable WorldgenInfoPayload info) {
        current = info;
        if (info == null) {
            samples = Map.of();
        }
    }

    /** The server's real terrain at the places {@link TerrainCheck} compares, by dimension. */
    public static void samples(Map<ResourceKey<Level>, TerrainCheck.Reference> levels) {
        samples = Map.copyOf(levels);
    }

    /** Null when the server runs an older version of the mod. */
    @Nullable
    public static TerrainCheck.Reference samples(ResourceKey<Level> dimension) {
        return samples.get(dimension);
    }

    public static boolean present() {
        return current != null;
    }

    public static long seed() {
        return current.seed();
    }

    @Nullable
    public static LevelGenInfo forDimension(ResourceKey<Level> dimension) {
        WorldgenInfoPayload info = current;
        if (info == null) {
            return null;
        }
        for (LevelGenInfo level : info.levels()) {
            if (level.dimension().equals(dimension)) {
                return level;
            }
        }
        return null;
    }
}
