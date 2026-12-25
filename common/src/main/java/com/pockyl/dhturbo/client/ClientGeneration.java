package com.pockyl.dhturbo.client;

import com.seibel.distanthorizons.core.level.DhClientLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

import com.pockyl.dhturbo.Config;
import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.dh.DhIntegration;
import com.pockyl.dhturbo.dh.LodTileWriter;
import com.pockyl.dhturbo.dh.WorkerPool;
import com.pockyl.dhturbo.platform.Platform;
import com.pockyl.dhturbo.surface.ColumnBuilder;
import com.pockyl.dhturbo.surface.NoiseBinder;
import com.pockyl.dhturbo.surface.ProfileTerrain;
import com.pockyl.dhturbo.surface.SurfaceSampler;
import com.pockyl.dhturbo.surface.TerrainCheck;
import com.pockyl.dhturbo.world.LevelGenInfo;
import com.pockyl.dhturbo.world.ReceivedWorldgen;
import com.pockyl.dhturbo.world.TerrainSupport;
import com.pockyl.dhturbo.world.WorldgenLoader;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side generation on servers that share their world generation ({@link ReceivedWorldgen}): builds one tile
 * writer per level from the client's own data packs, in the background, and only when it matches the server's.
 */
public final class ClientGeneration {
    private static final Map<LevelGenInfo, CompletableFuture<Optional<LodTileWriter>>> WRITERS = new ConcurrentHashMap<>();

    private ClientGeneration() {
    }

    /** Forgets everything about the server we left. */
    public static void reset() {
        ReceivedWorldgen.set(null);
        WRITERS.values().forEach(writer -> writer.thenAccept(built -> built.ifPresent(LodTileWriter::close)));
        WRITERS.clear();
        TerrainSupport.forgetWorld();
        if (Platform.INSTANCE.currentServer() == null) {
            WorkerPool.retire();
        }
    }

    /** Whether DH Turbo generates this multiplayer level on the client right now. */
    public static boolean active(DhClientLevel level) {
        return writer(level) != null;
    }

    /** The tile writer for the level, or null while it is being built or when the level cannot be generated here. */
    @Nullable
    public static LodTileWriter writer(DhClientLevel level) {
        if (!Config.turbo() || !ReceivedWorldgen.present() || !DhIntegration.generationWanted()
                || ((ClientLevelState) level).dhturbo$serverSendsLods()
                || !(level.levelWrapper.getWrappedMcObject() instanceof ClientLevel clientLevel)) {
            return null;
        }
        LevelGenInfo info = ReceivedWorldgen.forDimension(clientLevel.dimension());
        if (info == null || !Config.generates(clientLevel.dimension())) {
            return null;
        }
        long seed = ReceivedWorldgen.seed();
        CompletableFuture<Optional<LodTileWriter>> writer = WRITERS.computeIfAbsent(info,
                key -> CompletableFuture.supplyAsync(() -> build(level, clientLevel, key, seed), WorkerPool::execute));
        return writer.isDone() ? writer.join().orElse(null) : null;
    }

    /** The local player's block X and Z while it is in the dimension: its level object changes on every return. */
    private static List<int[]> playerIn(ResourceKey<Level> dimension) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.level().dimension() == dimension
                ? List.of(new int[]{player.getBlockX(), player.getBlockZ()}) : List.of();
    }

    /**
     * What is wrong with terrain made from settings that are not the server's to the letter, or null when it agrees with
     * the places the server sent. Mods add surface rules or biomes to the server's settings while it starts; that alone
     * says nothing about the shape of the land.
     */
    @Nullable
    private static String difference(LevelGenInfo.Resolved resolved, RegistryAccess worldgen, ClientLevel level, long seed) {
        TerrainCheck.Reference reference = ReceivedWorldgen.samples(level.dimension());
        if (reference == null) {
            return "different settings, and the server's version of DH Turbo is too old to compare the terrain itself";
        }
        SurfaceSampler sampler = new SurfaceSampler(worldgen, resolved.settings().value(), resolved.biomeSource(), seed);
        ProfileTerrain profile = ColumnBuilder.profiled(level.dimensionType()) ? new ProfileTerrain(sampler) : null;
        return TerrainCheck.compare(sampler, profile, reference, seed).reason();
    }

    private static Optional<LodTileWriter> build(DhClientLevel level, ClientLevel clientLevel, LevelGenInfo info, long seed) {
        try {
            RegistryAccess worldgen = WorldgenLoader.get();
            LevelGenInfo.Resolved resolved = info.resolve(worldgen);
            ResourceKey<Level> dimension = clientLevel.dimension();
            String problem = resolved == null ? "this game lacks its terrain settings or some of its biomes" : resolved.same() ? null
                    : difference(resolved, worldgen, clientLevel, seed);
            if (problem != null && (resolved == null || !Config.TRUST_SERVER_TERRAIN.get())) {
                DhTurbo.LOGGER.warn("The server generates {} with terrain this game does not have ({}); distant terrain there "
                        + "comes from Distant Horizons only. If mods and data packs are the same on both sides, "
                        + "trust_server_terrain in the DH Turbo config skips this check", info, problem);
                return Optional.empty();
            }
            if (!resolved.same()) {
                DhTurbo.LOGGER.info("The settings of {} differ from the server's, {}", info, problem == null
                        ? "but the terrain is the same" : "generating anyway as trust_server_terrain says: " + problem);
            }
            Registry<Biome> levelBiomes = clientLevel.registryAccess().registryOrThrow(Registries.BIOME);
            LodTileWriter writer = new LodTileWriter(level.levelWrapper, resolved.generator(), worldgen,
                    clientLevel.dimensionType(), seed,
                    biome -> biome.unwrapKey().flatMap(levelBiomes::getHolder).<Holder<Biome>>map(holder -> holder).orElse(biome),
                    WorldgenLoader.templates(), null, () -> playerIn(dimension), NoiseBinder.NONE);
            DhTurbo.LOGGER.info("Generating distant terrain of {} on this client", info);
            return Optional.of(writer);
        } catch (RuntimeException e) {
            DhTurbo.LOGGER.error("Could not set up client-side generation for {}", info, e);
            return Optional.empty();
        }
    }
}
