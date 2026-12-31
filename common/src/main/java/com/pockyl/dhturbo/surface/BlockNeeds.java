package com.pockyl.dhturbo.surface;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.DiskConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.RandomPatchConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.ReplaceSphereConfiguration;
import net.minecraft.world.level.levelgen.placement.BlockPredicateFilter;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Blocks a placed feature cannot do without. Data packs add dozens of features to a biome that swap one block for another
 * (basalt of volcanoes, sandstone of beaches), each tried a hundred times per chunk; where no such block is around they
 * all come to nothing, and leaving them out changes nothing: every placed feature has a random of its own.
 */
final class BlockNeeds {
    /** Each set by block id: at least one block of every set has to be there. */
    private final List<BitSet> sets;

    private BlockNeeds(List<BitSet> sets) {
        this.sets = sets;
    }

    /** Whether the feature may do something in a place with these blocks; null: no telling what is there. */
    boolean met(@Nullable BitSet present) {
        if (present != null) {
            for (BitSet set : sets) {
                if (!set.intersects(present)) {
                    return false;
                }
            }
        }
        return true;
    }

    static int id(BlockState state) {
        return BuiltInRegistries.BLOCK.getId(state.getBlock());
    }

    static BlockNeeds of(PlacedFeature feature, RegistryAccess registries) {
        List<BitSet> sets = new ArrayList<>();
        collect(feature, registries, sets);
        return new BlockNeeds(sets);
    }

    private static void collect(PlacedFeature feature, RegistryAccess registries, List<BitSet> sets) {
        for (PlacementModifier modifier : feature.placement()) {
            if (modifier.getClass() == BlockPredicateFilter.class
                    && write(PlacementModifier.CODEC, modifier, registries) instanceof JsonObject json) {
                sets.addAll(needs(json.get("predicate")));
            }
        }
        ConfiguredFeature<?, ?> configured = feature.feature().value();
        if (configured.config() instanceof RandomPatchConfiguration patch) {
            collect(patch.feature().value(), registries, sets);
        } else if (configured.feature() == Feature.DISK && configured.config() instanceof DiskConfiguration disk) {
            if (write(DiskConfiguration.CODEC, disk, registries) instanceof JsonObject json) {
                sets.addAll(needs(json.get("target")));
            }
        } else if (configured.feature() == Feature.REPLACE_BLOBS && configured.config() instanceof ReplaceSphereConfiguration blob) {
            BitSet target = new BitSet();
            target.set(id(blob.targetState));
            sets.add(target);
        } else if (configured.feature() == Feature.ORE && configured.config() instanceof OreConfiguration ore) {
            if (write(OreConfiguration.CODEC, ore, registries) instanceof JsonObject json && json.get("targets") instanceof JsonArray targets) {
                JsonArray tests = new JsonArray();
                targets.forEach(target -> tests.add(target.getAsJsonObject().get("target")));
                sets.addAll(any(tests));
            }
        }
    }

    @Nullable
    private static <T> JsonElement write(Codec<T> codec, T value, RegistryAccess registries) {
        try {
            return codec.encodeStart(RegistryOps.create(JsonOps.INSTANCE, registries), value).result().orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** What a block predicate or an ore's rule test needs; empty when it can be met without any certain block. */
    private static List<BitSet> needs(@Nullable JsonElement test) {
        if (!(test instanceof JsonObject json)) {
            return List.of();
        }
        JsonElement type = json.has("type") ? json.get("type") : json.get("predicate_type");
        String name = type == null ? "" : type.getAsString().replace("minecraft:", "");
        switch (name) {
            case "matching_blocks":
                return blocks(json.get("blocks"));
            case "block_match":
                return blocks(json.get("block"));
            case "blockstate_match":
                return json.get("block_state") instanceof JsonObject state ? blocks(state.get("Name")) : List.of();
            case "matching_block_tag", "tag_match":
                return json.get("tag") == null ? List.of() : tag(json.get("tag").getAsString());
            case "all_of":
                List<BitSet> all = new ArrayList<>();
                json.getAsJsonArray("predicates").forEach(each -> all.addAll(needs(each)));
                return all;
            case "any_of":
                return any(json.getAsJsonArray("predicates"));
            default:
                return List.of();
        }
    }

    /** One of the tests has to pass: a block from one need of each. */
    private static List<BitSet> any(JsonArray tests) {
        BitSet one = new BitSet();
        for (JsonElement test : tests) {
            List<BitSet> needs = needs(test);
            if (needs.isEmpty()) {
                return List.of();
            }
            BitSet rarest = needs.get(0);
            for (BitSet need : needs) {
                rarest = need.cardinality() < rarest.cardinality() ? need : rarest;
            }
            one.or(rarest);
        }
        return List.of(one);
    }

    private static List<BitSet> blocks(@Nullable JsonElement names) {
        BitSet ids = new BitSet();
        JsonArray list = new JsonArray();
        if (names instanceof JsonArray array) {
            list = array;
        } else if (names != null) {
            list.add(names);
        }
        for (JsonElement name : list) {
            String text = name.getAsString();
            if (text.startsWith("#")) {
                tag(text.substring(1)).forEach(ids::or);
                continue;
            }
            ResourceLocation key = ResourceLocation.tryParse(text);
            if (key != null) {
                BuiltInRegistries.BLOCK.getOptional(key).ifPresent(block -> ids.set(BuiltInRegistries.BLOCK.getId(block)));
            }
        }
        return List.of(ids);
    }

    private static List<BitSet> tag(String name) {
        ResourceLocation key = ResourceLocation.tryParse(name);
        if (key == null) {
            return List.of();
        }
        TagKey<Block> tag = TagKey.create(Registries.BLOCK, key);
        Registry<Block> all = BuiltInRegistries.BLOCK;
        BitSet ids = new BitSet();
        for (Block block : all) {
            if (block.defaultBlockState().is(tag)) {
                ids.set(all.getId(block));
            }
        }
        return List.of(ids);
    }
}
