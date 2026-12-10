package com.pockyl.dhturbo.compat;

import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.surface.NoiseWiring;

import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * C2ME's density function compiler replaces the router of every {@link RandomState} with compiled functions that
 * cannot be rewritten with this mod's column caches (0.4 on 1.21.1: {@code ClassCastException}; 0.3.6 on 1.21.11:
 * "Unsupported transformation"), so the generator gave up. Some versions keep the wired vanilla router
 * ({@code c2me$getOriginalNoiseRouter}); otherwise it is wired again from the settings ({@link NoiseWiring}). Both
 * compute the same values. SuperChunk bundles C2ME under its own package; a compiler under any other name is known by its
 * router refusing to be rewritten. Reflection only: C2ME is optional.
 */
public final class C2me {
    private static final String PACKAGE = "com.ishland.c2me.";
    private static final String SUPERCHUNK_PACKAGE = "dev.superchunk.com.ishland.c2me.";
    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private C2me() {
    }

    /**
     * The router of a random state as vanilla wires it: the state's own one unless C2ME or the like compiled it.
     *
     * @param settings the settings the state was created with
     * @param seed     the seed the state was created with
     */
    public static NoiseRouter router(RandomState state, NoiseGeneratorSettings settings, long seed) {
        NoiseRouter router = state.router();
        Method original = find(router.getClass());
        try {
            if (original != null && original.invoke(router) instanceof NoiseRouter plain) {
                return plain;
            }
            if (!isC2mePackage(router.finalDensity().getClass().getName()) && NoiseWiring.rewritable(router)) {
                return router;
            }
            return NoiseWiring.wire(state, settings, seed);
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (WARNED.compareAndSet(false, true)) {
                DhTurbo.LOGGER.warn("C2ME is installed and its compiled noise router cannot be undone", e);
            }
            return router;
        }
    }

    private static volatile boolean looked;
    @Nullable
    private static volatile Method method;

    @Nullable
    private static Method find(Class<?> type) {
        if (!looked) {
            Method found = null;
            try {
                found = type.getMethod("c2me$getOriginalNoiseRouter");
            } catch (NoSuchMethodException e) {
                // an older C2ME: wire the router again
            }
            method = found;
            looked = true;
        }
        return method;
    }

    private static boolean isC2mePackage(String className) {
        return className.startsWith(PACKAGE) || className.startsWith(SUPERCHUNK_PACKAGE);
    }
}
