package com.pockyl.dhturbo.surface;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.RandomState;

import com.pockyl.dhturbo.compat.FreeTerraForged;
import com.pockyl.dhturbo.compat.ReTerraForged;

import java.util.function.Supplier;

/**
 * Builds a {@link RandomState} of the generator so it computes the terrain like the level's own. Vanilla and data-pack
 * worlds need nothing; some terrain mods attach their state to the level's random state only ({@link ReTerraForged},
 * {@link FreeTerraForged}).
 */
@FunctionalInterface
public interface NoiseBinder {
    /** For generators without a server level (clients, tests): nothing to bind. */
    NoiseBinder NONE = Supplier::get;

    RandomState create(Supplier<RandomState> vanilla);

    /** Sets random states up the way the given level's own one is. */
    static NoiseBinder of(ServerLevel level) {
        return vanilla -> {
            RandomState state = FreeTerraForged.create(vanilla, level);
            ReTerraForged.bind(state, level);
            return state;
        };
    }
}
