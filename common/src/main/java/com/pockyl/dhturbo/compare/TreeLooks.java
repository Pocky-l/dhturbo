package com.pockyl.dhturbo.compare;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import com.pockyl.dhturbo.surface.BiomeLook;
import com.pockyl.dhturbo.surface.ColumnBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Distant trees per biome ({@code -Ddhturbo.compare.treelooks=true}): which biomes grow trees in the game and what
 * {@link BiomeLook} draws for them on tiles past tree replay.
 */
final class TreeLooks {
    private static final int STEP = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();

    private TreeLooks() {
    }

    static List<String> run(ServerLevel level, NoiseBasedChunkGenerator generator, ColumnBuilder builder) {
        List<String> report = new ArrayList<>();
        report.add("===== Distant trees per biome (BiomeLook) =====");
        Set<String> missing = new TreeSet<>();
        Set<String> drawn = new TreeSet<>();
        Set<String> treeless = new TreeSet<>();
        for (Holder<Biome> biome : generator.getBiomeSource().possibleBiomes()) {
            String name = biome.unwrapKey().map(key -> key.identifier().toString()).orElse("?");
            var steps = generator.getBiomeGenerationSettings(biome).features();
            Set<String> treeFeatures = new TreeSet<>();
            if (steps.size() > STEP) {
                for (Holder<PlacedFeature> holder : steps.get(STEP)) {
                    holder.value().getFeatures().forEach(configured -> {
                        // 26.3: features are data; the holder's key tells a modded one.
                        if (configured.value() instanceof TreeFeature) {
                            treeFeatures.add("tree");
                        } else {
                            configured.unwrapKey().filter(key -> !key.identifier().getNamespace().equals("minecraft"))
                                    .ifPresent(key -> treeFeatures.add(key.identifier().toString()));
                        }
                    });
                }
            }
            BiomeLook look = builder.distantTrees(biome);
            String line = String.format(Locale.ROOT, "%s: game %s; distant %s", name,
                    treeFeatures.isEmpty() ? "no trees" : String.join(",", treeFeatures),
                    look.tree() == null ? "none" : String.format(Locale.ROOT, "%s on %s %.2f, %d-%d high, r %.1f, %s",
                            BuiltInRegistries.BLOCK.getKey(look.tree().leaves().getBlock()).getPath(),
                            BuiltInRegistries.BLOCK.getKey(look.tree().log().getBlock()).getPath(), look.treeCoverage(),
                            look.tree().minHeight(), look.tree().maxHeight(), look.tree().radius(), look.tree().shape()));
            if (treeFeatures.isEmpty()) {
                treeless.add(line);
            } else if (look.tree() == null) {
                missing.add(line);
            } else {
                drawn.add(line);
            }
        }
        report.add("Grow trees but get none at a distance: " + missing.size());
        missing.forEach(line -> report.add("  " + line));
        report.add("Grow trees, drawn at a distance: " + drawn.size());
        drawn.forEach(line -> report.add("  " + line));
        report.add("No tree features: " + treeless.size());
        return report;
    }
}
