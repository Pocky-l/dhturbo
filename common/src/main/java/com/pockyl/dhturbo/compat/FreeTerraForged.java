package com.pockyl.dhturbo.compat;

import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.RandomState;

import com.pockyl.dhturbo.DhTurbo;

import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * FreeTerraForged grew out of {@link ReTerraForged} and reads its heightmap the same way, with two differences. Its
 * samplers are only wired into a {@link RandomState} built while the thread is marked as building the overworld's
 * ({@code FTFWorldGenContext.IS_VANILLA_OVERWORLD}, set around its {@code ChunkMap}); in any other they are constant 0
 * and no later call brings them back. The heightmap then comes from {@code FTFRandomState.initialize(RegistryAccess)}.
 * Reflection only: the mod is optional and its API is internal.
 */
public final class FreeTerraForged {
    private static final String WORLDGEN = "etcodehome.freeterraforged.world.worldgen.";
    private static final AtomicBoolean WARNED = new AtomicBoolean();
    @Nullable
    private static final Hooks HOOKS = Hooks.find();

    private FreeTerraForged() {
    }

    private record Hooks(Class<?> randomState, Method initialize, Method generatorContext, ThreadLocal<Boolean> overworld) {
        @Nullable
        @SuppressWarnings("unchecked")
        static Hooks find() {
            try {
                ClassLoader loader = FreeTerraForged.class.getClassLoader();
                Class<?> type = Class.forName(WORLDGEN + "FTFRandomState", false, loader);
                Class<?> context = Class.forName(WORLDGEN + "FTFWorldGenContext", true, loader);
                return new Hooks(type, type.getMethod("initialize", RegistryAccess.class), type.getMethod("generatorContext"),
                        (ThreadLocal<Boolean>) context.getField("IS_VANILLA_OVERWORLD").get(null));
            } catch (ClassNotFoundException e) {
                return null;
            } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
                DhTurbo.LOGGER.warn("FreeTerraForged is installed but its terrain hooks changed: its levels are left to Distant Horizons", e);
                return null;
            }
        }
    }

    /** Whether the level's terrain comes from FreeTerraForged's heightmap. */
    public static boolean shapes(ServerLevel level) {
        return HOOKS != null && context(level.getChunkSource().randomState()) != null;
    }

    /**
     * Builds a random state for the level with the level's FreeTerraForged heightmap in it, as the level's own one has
     * it. A plain one for levels without a heightmap. A failure is logged once and leaves the samplers without one, which
     * the terrain check ({@code TerrainCheck}) then reports, so the level is left to Distant Horizons.
     */
    public static RandomState create(Supplier<RandomState> vanilla, ServerLevel level) {
        if (HOOKS == null || !shapes(level)) {
            return vanilla.get();
        }
        RandomState state;
        HOOKS.overworld().set(true);
        try {
            state = vanilla.get();
        } finally {
            HOOKS.overworld().remove();
        }
        try {
            HOOKS.initialize().invoke(state, level.registryAccess());
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException e) {
            if (WARNED.compareAndSet(false, true)) {
                DhTurbo.LOGGER.warn("Could not read FreeTerraForged's terrain for {}", level.dimension().location(), e);
            }
        }
        return state;
    }

    @Nullable
    private static Object context(RandomState state) {
        if (HOOKS == null || !HOOKS.randomState().isInstance(state)) {
            return null;
        }
        try {
            return HOOKS.generatorContext().invoke(state);
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException e) {
            return null;
        }
    }
}
