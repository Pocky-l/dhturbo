package com.pockyl.dhturbo.surface;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.BlockReplacement;
import net.minecraft.world.level.levelgen.feature.DiskFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FossilFeature;
import net.minecraft.world.level.levelgen.feature.GeodeFeature;
import net.minecraft.world.level.levelgen.feature.LakeFeature;
import net.minecraft.world.level.levelgen.feature.MonsterRoomFeature;
import net.minecraft.world.level.levelgen.feature.OreFeature;
import net.minecraft.world.level.levelgen.feature.RandomBooleanSelectorFeature;
import net.minecraft.world.level.levelgen.feature.RandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.ReplaceBlobsFeature;
import net.minecraft.world.level.levelgen.feature.ScatteredOreFeature;
import net.minecraft.world.level.levelgen.feature.SimpleRandomSelectorFeature;
import net.minecraft.world.level.levelgen.feature.SnowAndFreezeFeature;
import net.minecraft.world.level.levelgen.feature.SpringFeature;
import net.minecraft.world.level.levelgen.feature.WeightedRandomSelectorFeature;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockStateMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.TagMatchTest;

import com.pockyl.dhturbo.DhTurbo;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Data packs and mods build much of what is seen from afar with features outside the vegetation step: disks and ore veins
 * that swap the ground (cliffs, shores, mud, paths), and trees whose placement asks for the blocks under them, down to the
 * granite blob a grove stands on (William Wythers' Overhauled Overworld does all of it). This class picks those features
 * and runs disks and veins on one {@link VirtualLevel}.
 * <p>
 * Disks and veins come by the hundred per chunk and overlap many times over, so they get their own runs of vanilla's
 * {@code DiskFeature} and {@code OreFeature}: with the same random, but only near the surface, only on the columns the tile
 * shows, and without asking again where nothing changed.
 */
final class GroundFeatures {
    /** Blocks under the ground a tile can show (cliffs) or a tree's placement asks for. */
    static final int DEPTH = 10;
    /** Features placed deeper than this under the ground cannot reach what is seen. */
    private static final int TOO_DEEP = 24;
    /** Blocks around the area the memory of asked places covers. */
    private static final int BORDER = 32;
    private static final int MAX_MEMO_BITS = 32;

    private final VirtualLevel level;
    private final Reaches reaches;
    private final int spacing;
    private final int shift;
    private final int minX;
    private final int minZ;
    private final int width;
    private final int depth;
    /** Per column: when it was written last, when it was asked last, and which heights (bits from {@link #DEPTH} down) said no. */
    private final int[] changed;
    private final int[] asked;
    private final int[] refused;
    private int now = 1;
    private DiskFeature disk;
    private int reach;
    /** Places the current vein was at hold its number. */
    private int[] seen = new int[0];
    private int vein;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    /**
     * @param spacing disks and veins only change columns on multiples of it (a power of two)
     * @param minX    the area features are placed in, {@code sizeX} by {@code sizeZ} blocks
     */
    GroundFeatures(VirtualLevel level, Reaches reaches, int spacing, int minX, int minZ, int sizeX, int sizeZ) {
        this.level = level;
        this.reaches = reaches;
        this.spacing = spacing;
        this.shift = Integer.numberOfTrailingZeros(spacing);
        this.minX = Math.floorDiv(minX - BORDER, spacing);
        this.minZ = Math.floorDiv(minZ - BORDER, spacing);
        this.width = (sizeX + 2 * BORDER) / spacing + 2;
        this.depth = (sizeZ + 2 * BORDER) / spacing + 2;
        this.changed = new int[width * depth];
        this.asked = new int[width * depth];
        this.refused = new int[width * depth];
    }

    // Which features.

    /** Never on the surface, or drawn by {@link RealLakes}. */
    private static boolean leftOut(Feature feature) {
        return feature instanceof LakeFeature || feature instanceof SpringFeature || feature instanceof GeodeFeature
                || feature instanceof MonsterRoomFeature || feature instanceof FossilFeature || feature instanceof SnowAndFreezeFeature
                || feature instanceof ScatteredOreFeature;
    }

    /**
     * Whether a feature of a data pack or mod can show on the surface: placed through a heightmap, or in a range of heights
     * unless it is a vein, which is inside the rock then. The game's own ones are left as they are.
     */
    static boolean shows(Holder<PlacedFeature> holder) {
        if (vanilla(holder)) {
            return false;
        }
        PlacedFeature feature = holder.value();
        boolean onSurface = feature.placement().stream().anyMatch(modifier -> modifier instanceof HeightmapPlacement);
        return all(feature).noneMatch(configured -> leftOut(configured)
                || !onSurface && configured instanceof OreFeature);
    }

    /** Whether the feature is the game's own (or at least goes by its name). */
    static boolean vanilla(Holder<PlacedFeature> holder) {
        return holder.unwrapKey().map(key -> key.identifier().getNamespace().equals("minecraft")).orElse(false);
    }

    /** Whether the feature only swaps blocks of the ground. */
    static boolean onlyGround(PlacedFeature feature) {
        return all(feature).allMatch(configured -> configured instanceof DiskFeature || configured instanceof OreFeature
                || configured instanceof RandomSelectorFeature || configured instanceof SimpleRandomSelectorFeature
                || configured instanceof RandomBooleanSelectorFeature || configured instanceof WeightedRandomSelectorFeature);
    }

    /** Whether it swaps blocks of the ground, for which the ground has to be known; a boulder lies on any. */
    static boolean swapsGround(PlacedFeature feature) {
        return all(feature).anyMatch(configured -> configured instanceof DiskFeature || configured instanceof OreFeature
                || configured instanceof ReplaceBlobsFeature);
    }

    /** Whether every feature type in it is the game's, so that replaying it leaves nothing out. */
    static boolean knownTypes(PlacedFeature feature) {
        return all(feature).allMatch(configured -> {
            var key = BuiltInRegistries.FEATURE_TYPE.getKey(configured.codec());
            return key != null && key.getNamespace().equals("minecraft");
        });
    }

    /** The feature and all it picks from. */
    static Stream<Feature> all(PlacedFeature feature) {
        return feature.getFeatures().map(Holder::value);
    }

    /** Whether it is a vein of one of these blocks. */
    static boolean veinOf(PlacedFeature feature, Set<Block> blocks) {
        return !blocks.isEmpty() && all(feature).anyMatch(configured -> configured instanceof OreFeature ore
                && ore.targetStates().stream().anyMatch(target -> blocks.contains(target.state().getBlock())));
    }

    /** The blocks these features' placements ask for two or more blocks below: only the veins there answer that. */
    static Set<Block> askedBelow(Collection<PlacedFeature> features, RegistryAccess registries) {
        Set<Block> blocks = new HashSet<>();
        for (PlacedFeature feature : features) {
            offsets(PlacedFeature.DIRECT_CODEC, feature, registries, asking -> {
                if (asking.getAsJsonArray("offset").get(1).getAsInt() > -2 || !asking.has("blocks")) {
                    return;
                }
                JsonElement names = asking.get("blocks");
                for (JsonElement name : names.isJsonArray() ? names.getAsJsonArray() : list(names)) {
                    Identifier key = Identifier.tryParse(name.getAsString());
                    if (key != null) {
                        BuiltInRegistries.BLOCK.getOptional(key).ifPresent(blocks::add);
                    }
                }
            });
        }
        return blocks;
    }

    private static JsonArray list(JsonElement element) {
        JsonArray array = new JsonArray();
        array.add(element);
        return array;
    }

    /** Shows every part of the written form that looks at another place than its own; false when it cannot be written. */
    private static <T> boolean offsets(Codec<T> codec, T value, RegistryAccess registries, Consumer<JsonObject> seen) {
        try {
            JsonElement json = codec.encodeStart(RegistryOps.create(JsonOps.INSTANCE, registries), value).result().orElse(null);
            if (json == null) {
                return false;
            }
            offsets(json, seen);
            return true;
        } catch (RuntimeException e) {
            DhTurbo.LOGGER.debug("Could not read what a feature asks for", e);
            return false;
        }
    }

    private static void offsets(JsonElement json, Consumer<JsonObject> seen) {
        if (json instanceof JsonArray array) {
            array.forEach(each -> offsets(each, seen));
        } else if (json instanceof JsonObject object) {
            if (object.get("offset") instanceof JsonArray offset && offset.size() == 3
                    && offset.get(0) instanceof JsonPrimitive number && number.isNumber()) {
                seen.accept(object);
            }
            object.entrySet().forEach(entry -> offsets(entry.getValue(), seen));
        }
    }

    /** How far around itself a disk's rules look, shared by all levels of a world. */
    static final class Reaches {
        private final RegistryAccess registries;
        /** By identity: configurations are records that hash all they hold. */
        private final Map<Identity, Integer> known = new ConcurrentHashMap<>();

        private record Identity(Object of) {
            @Override
            public boolean equals(Object other) {
                return other instanceof Identity same && same.of == of;
            }

            @Override
            public int hashCode() {
                return System.identityHashCode(of);
            }
        }

        Reaches(RegistryAccess registries) {
            this.registries = registries;
        }

        /** In blocks, or -1 when there is no telling. */
        int of(DiskFeature disk) {
            return known.computeIfAbsent(new Identity(disk), key -> {
                int[] far = {1};
                boolean read = offsets(DiskFeature.CODEC.codec(), disk, registries, asking -> {
                    JsonArray offset = asking.getAsJsonArray("offset");
                    far[0] = Math.max(far[0], Math.max(Math.abs(offset.get(0).getAsInt()), Math.abs(offset.get(2).getAsInt())));
                });
                // A provider with a name of its own is written as that name only, and a volume looks at more than one place.
                boolean volume = BlockPredicate.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, registries), disk.target()).result()
                        .map(json -> json.toString().contains("volume_match")).orElse(true);
                return read && !volume && disk.stateProvider().unwrapKey().isEmpty() ? far[0] : -1;
            });
        }
    }

    // The virtual level's side.

    /** Whether single blocks placed here are never looked at: between the columns the tile shows. */
    boolean between(BlockPos at) {
        return ((at.getX() | at.getZ()) & spacing - 1) != 0;
    }

    /** Whether something placed here cannot be seen; the ones after it then come out a little differently. */
    boolean tooDeep(BlockPos at) {
        return at.getY() < level.ground(at.getX(), at.getZ()) - TOO_DEEP;
    }

    /** A block was placed in this column. */
    void placed(int x, int z) {
        int column = column(x, z);
        if (column >= 0) {
            changed[column] = ++now;
        }
    }

    /** With wide columns the ground between them follows the column it belongs to; null where that one is as the terrain made it. */
    BlockState ground(int x, int y, int z) {
        if (spacing == 1) {
            return null;
        }
        int cornerX = x & -spacing;
        int cornerZ = z & -spacing;
        if (cornerX == x && cornerZ == z) {
            return null;
        }
        int column = column(cornerX, cornerZ);
        if (column >= 0 && changed[column] == 0) {
            return null;
        }
        int ground = level.ground(x, z);
        return y >= ground ? null : level.placed().get(cornerX, y - ground + level.ground(cornerX, cornerZ), cornerZ);
    }

    private int column(int x, int z) {
        int i = (x >> shift) - minX;
        int j = (z >> shift) - minZ;
        return i < 0 || j < 0 || i >= width || j >= depth ? -1 : i + j * width;
    }

    /** Highest place of a column a disk or vein can find anything but plain air at. */
    private int top(int x, int z, int ground) {
        return Math.max(Math.max(ground, level.seaLevel()), level.placed().top(x, z));
    }

    // Disks: DiskFeature.place.

    boolean disk(DiskFeature config, RandomSource random, BlockPos origin) {
        int radius = config.radius().sample(random);
        if (config != disk) {
            disk = config;
            reach = reaches.of(config);
            Arrays.fill(refused, 0);
        }
        boolean placed = false;
        int fromX = Mth.roundToward(origin.getX() - radius, spacing);
        int fromZ = Mth.roundToward(origin.getZ() - radius, spacing);
        for (int z = fromZ; z <= origin.getZ() + radius; z += spacing) {
            for (int x = fromX; x <= origin.getX() + radius; x += spacing) {
                int dx = x - origin.getX();
                int dz = z - origin.getZ();
                if (dx * dx + dz * dz <= radius * radius) {
                    placed |= diskColumn(config, random, x, z, origin.getY() - config.halfHeight(), origin.getY() + config.halfHeight());
                }
            }
        }
        return placed;
    }

    private boolean diskColumn(DiskFeature config, RandomSource random, int x, int z, int from, int to) {
        int ground = level.ground(x, z);
        int lowest = ground - DEPTH;
        int low = Math.max(from, lowest);
        int high = Math.min(to, top(x, z, ground));
        if (low > high) {
            return false;
        }
        int column = reach < 0 ? -1 : column(x, z);
        if (column >= 0) {
            if (refused[column] != 0 && changedSince(column, asked[column])) {
                refused[column] = 0;
            }
            asked[column] = now;
        }
        boolean placed = false;
        for (int y = high; y >= low; y--) {
            int bit = y - lowest;
            boolean remembers = column >= 0 && bit < MAX_MEMO_BITS;
            if (remembers && (refused[column] & 1 << bit) != 0) {
                continue;
            }
            pos.set(x, y, z);
            if (config.target().test(level.view, pos)) {
                BlockState state = config.stateProvider().value().getOptionalState(level.view, random, pos);
                if (state == null) {
                    continue;
                }
                placed = true;
                if (state != level.blockState(x, y, z)) {
                    level.place(x, y, z, state);
                    if (column >= 0) {
                        // What was refused beside it may be wanted now.
                        refused[column] = 0;
                        asked[column] = now;
                    }
                }
            } else if (remembers) {
                refused[column] |= 1 << bit;
            }
        }
        return placed;
    }

    /** Whether a block was placed since then in the column or as near to it as the disk's rules look. */
    private boolean changedSince(int column, int since) {
        int cells = (reach + spacing - 1) / spacing;
        int i = column % width;
        int j = column / width;
        for (int b = Math.max(0, j - cells); b <= Math.min(depth - 1, j + cells); b++) {
            for (int a = Math.max(0, i - cells); a <= Math.min(width - 1, i + cells); a++) {
                if (changed[a + b * width] > since) {
                    return true;
                }
            }
        }
        return false;
    }

    // Veins: OreFeature.place and doPlace.

    boolean vein(OreFeature config, RandomSource random, BlockPos origin) {
        int size = config.size();
        float angle = random.nextFloat() * (float) Math.PI;
        float half = size / 8.0F;
        int thick = Mth.ceil((size / 16.0F * 2.0F + 1.0F) / 2.0F);
        double fromX = origin.getX() + Math.sin(angle) * half;
        double toX = origin.getX() - Math.sin(angle) * half;
        double fromZ = origin.getZ() + Math.cos(angle) * half;
        double toZ = origin.getZ() - Math.cos(angle) * half;
        double fromY = origin.getY() + random.nextInt(3) - 2;
        double toY = origin.getY() + random.nextInt(3) - 2;
        int x0 = origin.getX() - Mth.ceil(half) - thick;
        int y0 = origin.getY() - 2 - thick;
        int z0 = origin.getZ() - Mth.ceil(half) - thick;
        int wide = 2 * (Mth.ceil(half) + thick);
        int high = 2 * (2 + thick);
        if (!reachesGround(x0, y0, z0, wide)) {
            return false;
        }
        double[] balls = new double[size * 4];
        for (int n = 0; n < size; n++) {
            float part = (float) n / size;
            double bulge = random.nextDouble() * size / 16.0;
            balls[n * 4] = Mth.lerp(part, fromX, toX);
            balls[n * 4 + 1] = Mth.lerp(part, fromY, toY);
            balls[n * 4 + 2] = Mth.lerp(part, fromZ, toZ);
            balls[n * 4 + 3] = ((Mth.sin((float) Math.PI * part) + 1.0F) * bulge + 1.0) / 2.0;
        }
        if (origin.getY() + thick + 2 < level.ground(origin.getX(), origin.getZ()) - TOO_DEEP) {
            return true;
        }
        boolean exposed = config.discardChanceOnAirExposure() > 0.0F;
        boolean plain = !exposed;
        for (BlockReplacement target : config.targetStates()) {
            Class<?> test = target.target().getClass();
            plain &= test == BlockMatchTest.class || test == TagMatchTest.class || test == BlockStateMatchTest.class;
        }
        dropInnerBalls(balls, size, exposed);
        if (seen.length < wide * high * wide) {
            seen = new int[wide * high * wide];
            vein = 0;
        }
        vein++;
        BlockState refusedState = null;
        boolean placed = false;
        for (int n = 0; n < size; n++) {
            double radius = balls[n * 4 + 3];
            if (radius < 0.0) {
                continue;
            }
            double cx = balls[n * 4];
            double cy = balls[n * 4 + 1];
            double cz = balls[n * 4 + 2];
            int lowX = Math.max(Mth.floor(cx - radius), x0);
            int lowY = Math.max(Mth.floor(cy - radius), y0);
            int lowZ = Math.max(Mth.floor(cz - radius), z0);
            int highX = Math.max(Mth.floor(cx + radius), lowX);
            int highY = Math.max(Mth.floor(cy + radius), lowY);
            int highZ = Math.max(Mth.floor(cz + radius), lowZ);
            for (int x = Mth.roundToward(lowX, spacing); x <= highX; x += spacing) {
                double dx = (x + 0.5 - cx) / radius;
                if (dx * dx >= 1.0) {
                    continue;
                }
                for (int z = Mth.roundToward(lowZ, spacing); z <= highZ; z += spacing) {
                    double dz = (z + 0.5 - cz) / radius;
                    if (dx * dx + dz * dz >= 1.0) {
                        continue;
                    }
                    int ground = level.ground(x, z);
                    int top = Math.min(highY, top(x, z, ground));
                    for (int y = Math.max(lowY, ground - DEPTH); y <= top; y++) {
                        double dy = (y + 0.5 - cy) / radius;
                        if (dx * dx + dy * dy + dz * dz >= 1.0) {
                            continue;
                        }
                        int index = x - x0 + (y - y0) * wide + (z - z0) * wide * high;
                        if (seen[index] == vein) {
                            continue;
                        }
                        seen[index] = vein;
                        BlockState state = level.blockState(x, y, z);
                        // Most of a vein lies in the same rock: asked once, unless chance or the blocks around decide.
                        if (state == refusedState) {
                            continue;
                        }
                        if (veinBlock(config, random, state, x, y, z)) {
                            placed = true;
                        } else if (plain) {
                            refusedState = state;
                        }
                    }
                }
            }
        }
        return placed;
    }

    private boolean veinBlock(OreFeature config, RandomSource random, BlockState state, int x, int y, int z) {
        pos.set(x, y, z);
        for (BlockReplacement target : config.targetStates()) {
            if (config.canPlaceOre(state, level::blockState, random, target, pos)) {
                level.place(x, y, z, target.state());
                return true;
            }
        }
        return false;
    }

    private static boolean inside(double[] balls, int inner, int outer) {
        double dr = balls[outer * 4 + 3] - balls[inner * 4 + 3];
        if (dr <= 0.0) {
            return false;
        }
        double dx = balls[inner * 4] - balls[outer * 4];
        double dy = balls[inner * 4 + 1] - balls[outer * 4 + 1];
        double dz = balls[inner * 4 + 2] - balls[outer * 4 + 2];
        return dr * dr > dx * dx + dy * dy + dz * dz;
    }

    private boolean reachesGround(int x0, int y0, int z0, int wide) {
        for (int x = x0; x <= x0 + wide; x++) {
            for (int z = z0; z <= z0 + wide; z++) {
                if (y0 <= level.ground(x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Balls inside another one add nothing. Without {@code ordered} the ones that stay may differ from vanilla's. */
    private static void dropInnerBalls(double[] balls, int size, boolean ordered) {
        if (!ordered) {
            // The middle ones are the largest: asking only what stays, from there outwards, leaves few to compare.
            int[] kept = new int[size];
            int count = 0;
            for (int n = 0; n < size; n++) {
                int a = size / 2 + ((n & 1) == 0 ? n / 2 : -(n + 1) / 2);
                boolean inside = a < 0 || a >= size;
                for (int k = 0; k < count && !inside; k++) {
                    inside = inside(balls, a, kept[k]);
                }
                if (!inside) {
                    kept[count++] = a;
                } else if (a >= 0 && a < size) {
                    balls[a * 4 + 3] = -1.0;
                }
            }
            return;
        }
        for (int a = 0; a < size - 1; a++) {
            if (balls[a * 4 + 3] <= 0.0) {
                continue;
            }
            for (int b = a + 1; b < size; b++) {
                if (balls[b * 4 + 3] <= 0.0) {
                    continue;
                }
                double dx = balls[a * 4] - balls[b * 4];
                double dy = balls[a * 4 + 1] - balls[b * 4 + 1];
                double dz = balls[a * 4 + 2] - balls[b * 4 + 2];
                double dr = balls[a * 4 + 3] - balls[b * 4 + 3];
                if (dr * dr > dx * dx + dy * dy + dz * dz) {
                    balls[(dr > 0.0 ? b : a) * 4 + 3] = -1.0;
                }
            }
        }
    }
}
