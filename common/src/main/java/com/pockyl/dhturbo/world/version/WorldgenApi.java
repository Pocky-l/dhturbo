package com.pockyl.dhturbo.world.version;

import it.unimi.dsi.fastutil.objects.ObjectList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.SimpleBlockConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.ticks.ProtoChunkTicks;

import com.pockyl.dhturbo.compat.StreamsReflowing;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What differs between Minecraft versions in world generation. Every line of the mod has this class with the same
 * methods, so a change to the generator merges into all of them.
 */
public final class WorldgenApi {
    /** Vanilla's margin around a beardifier's pieces. */
    private static final int BEARD_BOX_MARGIN = 24;

    private WorldgenApi() {
    }

    public static ProtoChunk protoChunk(ChunkPos pos, LevelHeightAccessor height, RegistryAccess registries) {
        return new ProtoChunk(pos, UpgradeData.EMPTY, height, containers(height, registries), null);
    }

    /** A chunk that only stands in for others: whoever asks for its blocks gets what {@code refusal} makes, thrown. */
    public static ProtoChunk standInChunk(LevelHeightAccessor height, RegistryAccess registries, Supplier<RuntimeException> refusal) {
        return new ProtoChunk(ChunkPos.ZERO, UpgradeData.EMPTY, height, containers(height, registries), null) {
            @Override
            public LevelChunkSection getSection(int index) {
                throw refusal.get();
            }
        };
    }

    public static ProtoChunk protoChunk(ChunkPos pos, LevelChunkSection[] sections, LevelHeightAccessor height,
                                        RegistryAccess registries) {
        return new ProtoChunk(pos, UpgradeData.EMPTY, sections, new ProtoChunkTicks<>(), new ProtoChunkTicks<>(), height,
                containers(height, registries), null);
    }

    /** A level keeps one for its chunks. */
    private static PalettedContainerFactory containers(LevelHeightAccessor height, RegistryAccess registries) {
        return height instanceof Level level ? level.palettedContainerFactory() : PalettedContainerFactory.create(registries);
    }

    public static void carve(NoiseBasedChunkGenerator generator, WorldGenRegion region, long seed, RandomState random,
                             BiomeManager biomes, StructureManager manager, ChunkAccess chunk) {
        generator.applyCarvers(region, seed, random, biomes, manager, chunk);
    }

    /** The carvers a biome runs in chunks (1.21.1 and older: the AIR carving step). */
    public static Iterable<Holder<ConfiguredWorldCarver<?>>> airCarvers(BiomeGenerationSettings settings) {
        return settings.getCarvers();
    }

    /** What a block becomes when the one beside it is {@code other}. */
    public static BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos,
                                         BlockPos beside) {
        return state.updateShape(level, level, pos, side, beside, other, level.getRandom());
    }

    /** The structures starting in a chunk, from the level's own generator state. */
    public static void createStarts(ChunkGenerator generator, ServerLevel level, ChunkAccess chunk) {
        generator.createStructures(level.registryAccess(), level.getChunkSource().getGeneratorState(),
                level.structureManager(), chunk, level.getStructureManager(), level.dimension());
    }

    /** {@code biomes}: the generator's, or what the structure is to see around it. */
    public static StructureStart start(Holder<Structure> holder, RegistryAccess registries, ChunkGenerator generator,
                                       BiomeSource biomes, RandomState random, StructureTemplateManager templates, long seed, ChunkPos pos,
                                       LevelHeightAccessor height) {
        return start(holder, registries, generator, biomes, random, templates, seed, pos, height, holder.value().biomes()::contains);
    }

    /** {@code fitting}: the biomes the structure may stand in, instead of its own. */
    public static StructureStart start(Holder<Structure> holder, RegistryAccess registries, ChunkGenerator generator,
                                       BiomeSource biomes, RandomState random, StructureTemplateManager templates, long seed, ChunkPos pos,
                                       LevelHeightAccessor height, Predicate<Holder<Biome>> fitting) {
        Structure structure = holder.value();
        if (StreamsReflowing.INSTALLED) {
            return startWithoutHooks(structure, new Structure.GenerationContext(registries, generator, biomes, random, templates,
                    seed, pos, height, fitting));
        }
        // The level key only labels the game's profiler.
        return structure.generate(holder, Level.OVERWORLD, registries, generator, biomes, random, templates, seed, pos, 0,
                height, fitting);
    }

    /** {@code Structure.generate} without what other mods do around it. */
    private static StructureStart startWithoutHooks(Structure structure, Structure.GenerationContext context) {
        return structure.findValidGenerationPoint(context)
                .map(stub -> new StructureStart(structure, context.chunkPos(), 0, stub.getPiecesBuilder().build()))
                .filter(StructureStart::isValid)
                .orElse(StructureStart.INVALID_START);
    }

    /** Vanilla's beardifier answers only inside the box of what it holds, 24 blocks around it. */
    public static Beardifier beardifier(ObjectList<Beardifier.Rigid> rigids, ObjectList<JigsawJunction> junctions) {
        BoundingBox box = null;
        for (Beardifier.Rigid rigid : rigids) {
            box = box == null ? rigid.box() : BoundingBox.encapsulating(box, rigid.box());
        }
        for (JigsawJunction junction : junctions) {
            BoundingBox point = new BoundingBox(new BlockPos(junction.getSourceX(), junction.getSourceGroundY(), junction.getSourceZ()));
            box = box == null ? point : BoundingBox.encapsulating(box, point);
        }
        return new Beardifier(List.copyOf(rigids), List.copyOf(junctions), box == null ? null : box.inflatedBy(BEARD_BOX_MARGIN));
    }

    /** The same router with another final density. */
    public static NoiseRouter withFinalDensity(NoiseRouter router, DensityFunction finalDensity) {
        return new NoiseRouter(router.barrierNoise(), router.fluidLevelFloodednessNoise(),
                router.fluidLevelSpreadNoise(), router.lavaNoise(), router.temperature(), router.vegetation(),
                router.continents(), router.erosion(), router.depth(), router.ridges(),
                router.preliminarySurfaceLevel(), finalDensity, router.veinToggle(), router.veinRidged(),
                router.veinGap());
    }

    /** {@code seaLevel} is where the temperature drop starts. */
    public static boolean coldEnoughToSnow(Biome biome, BlockPos pos, int seaLevel) {
        return biome.coldEnoughToSnow(pos, seaLevel);
    }

    public static int lightBlock(BlockState state) {
        return state.getLightDampening();
    }

    public static boolean generateStructures(ServerLevel level) {
        return level.getServer().getWorldGenSettings().options().generateStructures();
    }

    /** The surface step of a chunk. */
    public static void buildSurface(NoiseBasedChunkGenerator generator, ChunkAccess chunk, WorldGenerationContext context,
                                    RandomState random, StructureManager manager, BiomeManager biomes, Blender blender) {
        generator.buildSurface(chunk, context, random, manager, biomes,
                manager.registryAccess().lookupOrThrow(Registries.BIOME), blender);
    }

    /** The block providers of a biome's flowers, the plain block features bone meal can grow. */
    public static List<BlockStateProvider> flowerProviders(Biome biome) {
        return biome.getGenerationSettings().getBoneMealFeatures().stream()
                .map(ConfiguredFeature::config)
                .filter(SimpleBlockConfiguration.class::isInstance)
                .map(config -> ((SimpleBlockConfiguration) config).toPlace())
                .toList();
    }

    /** A provider's block without a level; the rule based ones read the level, so they throw here. */
    public static BlockState state(BlockStateProvider provider, RandomSource random, BlockPos pos) {
        return provider.getState(null, random, pos);
    }

    /** Sets a block as a world generation region does; {@code flags} are the ones its {@code setBlock} got. */
    public static BlockState setBlock(ChunkAccess chunk, BlockPos pos, BlockState state, int flags) {
        return chunk.setBlockState(pos, state, flags);
    }

    /** As {@code WorldGenRegion.setBlock}: the position the block asks to post process, which can be another one. */
    public static void markPostProcessing(WorldGenRegion region, BlockState state, BlockPos pos, int flags) {
        if ((flags & Block.UPDATE_KNOWN_SHAPE) == 0) {
            BlockPos target = state.getPostProcessPos(region, pos);
            if (target != null) {
                region.getChunk(target).markPosForPostprocessing(target);
            }
        }
    }
}
