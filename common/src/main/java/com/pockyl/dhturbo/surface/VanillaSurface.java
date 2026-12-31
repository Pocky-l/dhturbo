package com.pockyl.dhturbo.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.BlockColumn;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import net.minecraft.world.level.levelgen.material.condition.ConditionEvaluator;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.OreVeinRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;

import com.pockyl.dhturbo.DhTurbo;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * The world's own material rules on columns that were never generated as chunks: grass, dirt, sand, gravel shores,
 * calcite, coarse dirt, mud, snow and ice on mountains, badlands clay bands, plus vanilla's two surface extensions
 * (badlands hoodoos, frozen ocean icebergs). Works for every data pack and mod that defines its surface with rules.
 * <p>
 * A column is laid out the way the noise step leaves it (rock up to the ground, water up to sea level, air above) and
 * then goes through the same loop as {@code MaterialSystem.buildSurface}, but only over the top {@link #DEPTH} blocks:
 * deeper rules (deepslate, bedrock) are never seen from afar. Caves are ignored, so the rock reaches down to the bottom
 * of the world. Ore veins are material rules too, but they are left out: they cost more than the rest of a column and
 * only show on the sea floor, where nobody looks from afar.
 * <p>
 * The rules run as a {@link SurfaceProgram}, the game's own objects only where a mod brings kinds of its own; when the
 * program and the game's rules disagree on sample blocks, everything runs on the game's objects.
 * <p>
 * Not thread-safe: every tile uses its own {@link Pass}.
 */
public final class VanillaSurface {
    /** Blocks below the surface that get rules; badlands cliffs show their bands deeper. */
    private static final int DEPTH = 8;
    private static final int BADLANDS_DEPTH = 96;
    /** Sample columns per biome, and blocks per column, on which the program has to agree with the game's rules. */
    private static final int CHECKED_COLUMNS = 4;
    private static final int CHECKED_BLOCKS = 24;

    private final SurfaceSampler sampler;
    private final MaterialRule rules;
    private final NoiseGeneratorSettings settings;
    private final MaterialSystem system;
    private final WorldGenerationContext context;
    private final LevelHeightAccessor heightAccessor;
    private final BlockState defaultBlock;
    private final BlockState defaultFluid;
    /** Rock is rock and the fluid is one: a fresh column needs no look at its blocks to know its depths. */
    private final boolean plainBlocks;
    private final BiomeZoom zoom;
    private final PreliminarySurface preliminary;
    private final SurfaceProgram program;
    private final ThreadLocal<Pass> passes = ThreadLocal.withInitial(Pass::new);

    public VanillaSurface(NoiseBasedChunkGenerator generator, SurfaceSampler sampler, long seed) {
        this.sampler = sampler;
        this.settings = generator.generatorSettings().value();
        this.rules = withoutVeins(settings.materialRule().value());
        this.system = sampler.randomState().surfaceSystem();
        this.heightAccessor = LevelHeightAccessor.create(sampler.minY(), sampler.maxY() - sampler.minY());
        this.context = new WorldGenerationContext(generator, heightAccessor);
        this.defaultBlock = settings.defaultBlock();
        this.defaultFluid = settings.defaultFluid();
        this.plainBlocks = rock(defaultBlock) && !defaultFluid.isAir() && !defaultFluid.getFluidState().isEmpty();
        this.zoom = new BiomeZoom(sampler, BiomeManager.obfuscateSeed(seed));
        this.preliminary = new PreliminarySurface(sampler, system.preliminarySurfaceFunction());
        this.program = checkedProgram(List.copyOf(generator.getBiomeSource().possibleBiomes()));
    }

    private static boolean rock(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty();
    }

    /** The translated rules if they put the same blocks as the game's on samples of every biome, else the game's. */
    private SurfaceProgram checkedProgram(List<Holder<Biome>> possible) {
        long start = System.nanoTime();
        SurfaceProgram original = new SurfaceProgram(rules, sampler.randomState(), context, false);
        try {
            SurfaceProgram translated = new SurfaceProgram(rules, sampler.randomState(), context, true);
            String difference = difference(translated, original, possible);
            if (difference == null) {
                DhTurbo.LOGGER.debug("Surface rules translated for {} biomes in {} ms, all of them: {}", possible.size(),
                        (System.nanoTime() - start) / 1_000_000, translated.complete());
                return translated;
            }
            DhTurbo.LOGGER.info("Surface rules run as the game's own objects, slower: {}", difference);
        } catch (RuntimeException | LinkageError e) {
            DhTurbo.LOGGER.info("Surface rules run as the game's own objects, slower: they cannot be translated", e);
        }
        return original;
    }

    @Nullable
    private String difference(SurfaceProgram translated, SurfaceProgram original, List<Holder<Biome>> possible) {
        Pass ours = new Pass(translated);
        Pass theirs = new Pass(original);
        Random random = new Random(1);
        int minY = sampler.minY();
        int height = sampler.maxY() - minY;
        for (Holder<Biome> biome : possible) {
            for (int n = 0; n < CHECKED_COLUMNS; n++) {
                int x = random.nextInt(60_000) - 30_000;
                int z = random.nextInt(60_000) - 30_000;
                int slope = random.nextInt(4);
                Heights heights = (blockX, blockZ) -> 64 + (blockX - x) * slope - (blockZ - z) * slope;
                int level = ours.sample(biome, x, z, heights);
                int expectedLevel = theirs.sample(biome, x, z, heights);
                if (level != expectedLevel) {
                    return "preliminary surface at " + x + " " + z + " is " + expectedLevel + ", not " + level;
                }
                for (int k = 0; k < CHECKED_BLOCKS; k++) {
                    // Half of the blocks at the usual surface heights, most of them close to a surface.
                    int y = k % 2 == 0 ? minY + random.nextInt(height) : Math.max(minY, sampler.seaLevel() - 8 + random.nextInt(48));
                    int above = 1 + (k % 4 == 0 ? random.nextInt(40) : random.nextInt(5));
                    int below = 1 + (k % 3 == 0 ? random.nextInt(4) : random.nextInt(200));
                    int water = k % 3 == 1 ? y + above + random.nextInt(8) : Integer.MIN_VALUE;
                    BlockState made = ours.run.block(biome, y, above, below, water);
                    // Any block of the stretch the answer holds for will do as well.
                    int down = random.nextInt(Math.min(ours.run.repeats(), Math.min(below - 1, y - minY)) + 1);
                    y -= down;
                    above += down;
                    below -= down;
                    BlockState expected = theirs.run.block(biome, y, above, below, water);
                    if (made != expected) {
                        return biome.getRegisteredName() + " at " + x + " " + y + " " + z + " is " + expected + ", not " + made;
                    }
                }
            }
        }
        return null;
    }

    /** Whether the rules run as a translated program, not as the game's own objects from the root on. */
    public boolean translated() {
        return program.translated;
    }

    /** The rule without its ore veins; vanilla's stand at the top of its sequence, beside the surface. */
    private static MaterialRule withoutVeins(MaterialRule rule) {
        return switch (rule) {
            case MaterialRule.HolderHolder(Holder<MaterialRule> holder) -> withoutVeins(holder.value());
            case ConditionRule(var condition, MaterialRule then) -> new ConditionRule(condition, withoutVeins(then));
            case SequenceRule(List<MaterialRule> sequence) -> new SequenceRule(sequence.stream()
                    .filter(entry -> !veins(entry)).map(VanillaSurface::withoutVeins).toList());
            default -> rule;
        };
    }

    private static boolean veins(MaterialRule rule) {
        return switch (rule) {
            case MaterialRule.HolderHolder(Holder<MaterialRule> holder) -> veins(holder.value());
            case ConditionRule(var condition, MaterialRule then) -> veins(then);
            case OreVeinRule vein -> true;
            default -> false;
        };
    }

    /** Ground heights the {@code steep} rule compares. */
    public interface Heights {
        /** First free Y above the column holding the block (water counts, like vanilla's heightmap at that step). */
        int at(int x, int z);
    }

    /** What fills an open block of a world without a single surface. */
    static BlockState open(int y, int seaLevel, BlockState fluid) {
        if (y >= seaLevel) {
            return Blocks.AIR.defaultBlockState();
        }
        return y < Math.min(-54, seaLevel) ? Blocks.LAVA.defaultBlockState() : fluid;
    }

    /**
     * Starts the columns of one tile on this thread.
     *
     * @param exactBiomes every block's own biome (detailed tiles); otherwise the column takes the biome at its surface
     *                    for all its blocks, since wide columns rarely share a biome quart and sampling it per block
     *                    cost more than the rest of the tile
     */
    public Pass pass(int originX, int originZ, Heights heights, boolean exactBiomes) {
        Pass pass = passes.get();
        pass.heights = heights;
        pass.exactBiomes = exactBiomes;
        pass.singleBlocks = false;
        return pass;
    }

    /** A column after the surface step: blocks from {@link #bottom} (inclusive) to {@link #top} (exclusive). */
    public static final class Column {
        private BlockState[] blocks = new BlockState[0];
        private int bottom;
        private int top;
        private Holder<Biome> biome;

        public int bottom() {
            return bottom;
        }

        public int top() {
            return top;
        }

        public BlockState at(int y) {
            return blocks[y - bottom];
        }

        /** The biome at the column's surface, as the level reports it (with vanilla's fuzzy zoom). */
        public Holder<Biome> biome() {
            return biome;
        }

        /**
         * A copy with the blocks data packs swapped in its ground; where they took the top away, the column ends lower.
         *
         * @param ground first Y above the terrain's rock
         * @param blocks from the top one down, null where the block stays
         * @param rock   what is under the column
         */
        Column shaped(int ground, BlockState[] blocks, BlockState rock) {
            int deepest = blocks.length;
            while (deepest > 0 && blocks[deepest - 1] == null) {
                deepest--;
            }
            Column shaped = new Column();
            shaped.biome = biome;
            shaped.bottom = Math.min(bottom, ground - deepest);
            shaped.top = top;
            shaped.blocks = new BlockState[Math.max(0, top - shaped.bottom)];
            int added = Math.min(shaped.blocks.length, bottom - shaped.bottom);
            Arrays.fill(shaped.blocks, 0, added, rock);
            System.arraycopy(this.blocks, 0, shaped.blocks, added, shaped.blocks.length - added);
            for (int k = 0; k < deepest; k++) {
                int y = ground - 1 - k;
                if (blocks[k] != null && y < top) {
                    shaped.blocks[y - shaped.bottom] = blocks[k];
                }
            }
            while (shaped.top > shaped.bottom && shaped.at(shaped.top - 1).isAir()) {
                shaped.top--;
            }
            return shaped;
        }

        /** A copy that stays valid after the next column of its pass. */
        public Column copy() {
            Column copy = new Column();
            copy.blocks = Arrays.copyOf(blocks, Math.max(0, top - bottom));
            copy.bottom = bottom;
            copy.top = top;
            copy.biome = biome;
            return copy;
        }
    }

    /** The material rules set up for one thread; see {@link #pass}. Use it on that thread only, one tile at a time. */
    public final class Pass {
        private final BiomeZoom.View biomeView = zoom.view();
        private final SurfaceRun run;
        /** The game's rule objects take a while to set up, so each thread keeps its own. */
        @Nullable
        private GameRules foreign;
        private final SurfaceProgram program;
        private Heights heights;
        private boolean exactBiomes;
        private final Column column = new Column();
        private int columnX;
        private int columnZ;
        private Holder<Biome> columnBiome;
        /** Whether the rules stand on the column of the last {@link #profileBlock}. */
        private boolean singleBlocks;
        private final BlockColumn blockColumn = new BlockColumn() {
            @Override
            public BlockState getBlock(int y) {
                if (y < column.bottom) {
                    return y < sampler.minY() ? Blocks.VOID_AIR.defaultBlockState() : defaultBlock;
                }
                return y >= column.top ? Blocks.AIR.defaultBlockState() : column.blocks[y - column.bottom];
            }

            @Override
            public void setBlock(int y, BlockState state) {
                if (y >= column.bottom && y < sampler.maxY()) {
                    grow(y + 1);
                    column.blocks[y - column.bottom] = state;
                }
            }
        };

        private Pass() {
            this(VanillaSurface.this.program);
        }

        private Pass(SurfaceProgram program) {
            this.program = program;
            this.run = new SurfaceRun(program, system, preliminary, sampler.seaLevel(), new SurfaceRun.Foreign() {
                @Override
                public void column(int x, int z) {
                    gameRules().column(x, z);
                }

                @Override
                public void block(int stoneAbove, int stoneBelow, int waterHeight, int x, int y, int z) {
                    gameRules().context.updateY(stoneAbove, stoneBelow, waterHeight, y);
                }

                @Override
                public BlockState rule(int index, int x, int y, int z) {
                    return gameRules().rules.get(index).tryApply(x, y, z);
                }

                @Override
                public boolean condition(int index) {
                    return gameRules().conditions.get(index).test();
                }
            });
        }

        private GameRules gameRules() {
            GameRules game = foreign;
            if (game == null) {
                game = new GameRules(this);
                foreign = game;
            }
            return game;
        }

        /** Sets a column of the given biome up to compare rule sets; returns the preliminary surface under it. */
        private int sample(Holder<Biome> biome, int x, int z, Heights heights) {
            this.heights = heights;
            columnX = x;
            columnZ = z;
            columnBiome = biome;
            run.column(x, z, heights);
            if (program.translated) {
                return run.minSurfaceLevel();
            }
            gameRules().column(x, z);
            return gameRules().context.getMinSurfaceLevel();
        }

        /** The column's biome as the level reports it (vanilla's fuzzy zoom of the noise biomes). */
        public Holder<Biome> biome(int x, int y, int z) {
            return exactBiomes ? biomeView.dense(x, y, z) : biomeView.sparse(x, y, z);
        }

        /**
         * Runs the surface step on the column at (x, z) whose rock ends below {@code ground} (first non-solid Y).
         * The result is valid until the next call.
         */
        public Column column(int x, int z, int ground) {
            return column(x, z, ground, false);
        }

        /**
         * The block on top of the column {@link #column} would make, or null when it is empty; blocks below it are left
         * out, which is most of the work.
         */
        @Nullable
        BlockState top(int x, int z, int ground) {
            Column made = column(x, z, ground, true);
            return made.top > made.bottom ? made.at(made.top - 1) : null;
        }

        /** @param topOnly stop below the first block that stays */
        private Column column(int x, int z, int ground, boolean topOnly) {
            int seaLevel = sampler.seaLevel();
            int minY = sampler.minY();
            columnX = x;
            columnZ = z;
            singleBlocks = false;
            int surface = Math.max(ground, seaLevel);
            Holder<Biome> topBiome = biome(x, surface, z);
            columnBiome = topBiome;
            column.biome = topBiome;
            boolean eroded = topBiome.is(Biomes.ERODED_BADLANDS);
            boolean badlands = eroded || topBiome.is(Biomes.BADLANDS) || topBiome.is(Biomes.WOODED_BADLANDS);
            boolean frozenOcean = topBiome.is(Biomes.FROZEN_OCEAN) || topBiome.is(Biomes.DEEP_FROZEN_OCEAN);
            column.bottom = Math.max(minY, Math.min(ground, seaLevel) - (badlands ? BADLANDS_DEPTH : DEPTH));
            column.top = column.bottom;
            reserve(surface);
            Arrays.fill(column.blocks, 0, Math.max(0, ground - column.bottom), defaultBlock);
            if (ground < seaLevel) {
                Arrays.fill(column.blocks, Math.max(0, ground - column.bottom), seaLevel - column.bottom, defaultFluid);
            }
            if (eroded) {
                system.erodedBadlandsExtension(blockColumn, x, z, surface, heightAccessor);
            }
            run.column(x, z, heights);
            // Icebergs build on what the rules left of the column.
            boolean stopAtTop = topOnly && !frozenOcean;
            if (plainBlocks && !eroded) {
                if (!stopAtTop || ground >= seaLevel) {
                    // Without caves the rock reaches the bottom of the world.
                    rock(ground, 0, column.bottom, minY, ground < seaLevel ? seaLevel : Integer.MIN_VALUE, stopAtTop);
                }
            } else {
                int stoneDepthAbove = 0;
                int waterHeight = Integer.MIN_VALUE;
                for (int y = column.top - 1; y >= column.bottom; y--) {
                    BlockState state = column.blocks[y - column.bottom];
                    if (state.isAir()) {
                        stoneDepthAbove = 0;
                        waterHeight = Integer.MIN_VALUE;
                    } else if (!state.getFluidState().isEmpty()) {
                        if (waterHeight == Integer.MIN_VALUE) {
                            waterHeight = y + 1;
                        }
                    } else {
                        stoneDepthAbove++;
                        if (state == defaultBlock) {
                            block(y, stoneDepthAbove, y - minY + 1, waterHeight);
                        }
                    }
                    if (stopAtTop && !column.blocks[y - column.bottom].isAir()) {
                        break;
                    }
                }
            }
            if (frozenOcean) {
                system.frozenOceanExtension(minSurfaceLevel(), topBiome.value(), blockColumn,
                        new BlockPos.MutableBlockPos(), x, z, surface);
            }
            // The extensions may leave air on top.
            while (column.top > column.bottom && column.blocks[column.top - 1 - column.bottom].isAir()) {
                column.top--;
            }
            return column;
        }

        private int minSurfaceLevel() {
            if (program.translated) {
                return run.minSurfaceLevel();
            }
            gameRules().column(columnX, columnZ);
            return gameRules().context.getMinSurfaceLevel();
        }

        /** Applies the rules to a block of rock. */
        private void block(int y, int stoneAbove, int stoneBelow, int waterHeight) {
            BlockState replaced = run.block(exactBiomes ? biomeView.dense(columnX, y, columnZ) : columnBiome, y,
                    stoneAbove, stoneBelow, waterHeight);
            if (replaced != null) {
                column.blocks[y - column.bottom] = replaced;
            }
        }

        /**
         * Applies the rules to a run of rock, stretch by stretch of blocks with the same answer.
         *
         * @param top       first Y above the rock
         * @param depth     blocks of rock counted above it already
         * @param end       lowest block that gets rules
         * @param rockEnd   lowest block of the run of rock
         * @param stopAtTop stop below the first block that is not air afterwards
         */
        private void rock(int top, int depth, int end, int rockEnd, int waterHeight, boolean stopAtTop) {
            int y = top - 1;
            while (y >= end) {
                Holder<Biome> biome = exactBiomes ? biomeView.dense(columnX, y, columnZ) : columnBiome;
                BlockState replaced = run.block(biome, y, depth + top - y, y - rockEnd + 1, waterHeight);
                if (stopAtTop && (replaced == null || !replaced.isAir())) {
                    if (replaced != null) {
                        column.blocks[y - column.bottom] = replaced;
                    }
                    return;
                }
                int last = y - Math.min(run.repeats(), y - end);
                if (exactBiomes) {
                    int known = biomeView.lowest();
                    while (known > last && biomeView.dense(columnX, known - 1, columnZ) == biome) {
                        known = biomeView.lowest();
                    }
                    last = Math.max(last, known);
                }
                if (replaced != null) {
                    Arrays.fill(column.blocks, last - column.bottom, y + 1 - column.bottom, replaced);
                }
                y = last - 1;
            }
        }

        /**
         * Runs the surface step on a whole column of a world without a single surface (the Nether, the End): solid
         * blocks from {@code solid} (index 0 = the bottom of the world), the default fluid in open blocks below sea
         * level, then the rules over every block with vanilla's stone depths above and below, like
         * {@code MaterialSystem.buildSurface}. The result is valid until the next call.
         */
        public Column profileColumn(int x, int z, boolean[] solid) {
            int seaLevel = sampler.seaLevel();
            int minY = sampler.minY();
            columnX = x;
            columnZ = z;
            singleBlocks = false;
            columnBiome = biome(x, Math.max(seaLevel, minY), z);
            column.bottom = minY;
            column.top = minY;
            reserve(minY + solid.length);
            for (int i = 0; i < solid.length; i++) {
                int y = minY + i;
                column.blocks[i] = solid[i] ? defaultBlock : open(y, seaLevel, defaultFluid);
            }
            run.column(x, z, heights);
            int stoneDepthAbove = 0;
            int waterHeight = Integer.MIN_VALUE;
            for (int y = column.top - 1; y >= column.bottom; y--) {
                if (plainBlocks && solid[y - minY]) {
                    int top = y + 1;
                    while (y > minY && solid[y - 1 - minY]) {
                        y--;
                    }
                    // Fluid does not reset the depth: rock below a lake counts on from the rock above it.
                    rock(top, stoneDepthAbove, y, y, waterHeight, false);
                    stoneDepthAbove += top - y;
                    continue;
                }
                BlockState state = column.blocks[y - column.bottom];
                if (state.isAir()) {
                    stoneDepthAbove = 0;
                    waterHeight = Integer.MIN_VALUE;
                } else if (!state.getFluidState().isEmpty()) {
                    if (waterHeight == Integer.MIN_VALUE) {
                        waterHeight = y + 1;
                    }
                } else {
                    // Only in a world whose default fluid or block is something else than its name says.
                    int stoneBottom = y;
                    while (stoneBottom > minY && solid[stoneBottom - 1 - minY]) {
                        stoneBottom--;
                    }
                    stoneDepthAbove++;
                    if (state == defaultBlock) {
                        block(y, stoneDepthAbove, y - stoneBottom + 1, waterHeight);
                    }
                }
            }
            return column;
        }

        /**
         * One solid block of {@link #profileColumn}, for features that look at a few blocks of a column: the rules only
         * know the rock and fluid around the block, so the others need not be worked out.
         */
        public BlockState profileBlock(int x, int z, boolean[] solid, int y) {
            int seaLevel = sampler.seaLevel();
            int minY = sampler.minY();
            if (!singleBlocks || x != columnX || z != columnZ) {
                columnX = x;
                columnZ = z;
                columnBiome = biome(x, Math.max(seaLevel, minY), z);
                run.column(x, z, heights);
                singleBlocks = true;
            }
            int stoneDepthAbove = 1;
            int waterHeight = Integer.MIN_VALUE;
            for (int above = y + 1; above - minY < solid.length; above++) {
                if (solid[above - minY]) {
                    stoneDepthAbove++;
                } else if (open(above, seaLevel, defaultFluid).isAir()) {
                    break;
                } else {
                    // The highest fluid under the next air counts.
                    waterHeight = above + 1;
                }
            }
            int stoneBottom = y;
            while (stoneBottom > minY && solid[stoneBottom - 1 - minY]) {
                stoneBottom--;
            }
            BlockState replaced = run.block(exactBiomes ? biomeView.dense(x, y, z) : columnBiome, y, stoneDepthAbove,
                    y - stoneBottom + 1, waterHeight);
            return replaced != null ? replaced : defaultBlock;
        }

        /** Makes room up to {@code top} (exclusive); the caller fills it. */
        private void reserve(int top) {
            int size = Math.max(0, top - column.bottom);
            if (column.blocks.length < size) {
                column.blocks = new BlockState[Math.max(size, column.blocks.length * 2)];
            }
            column.top = Math.max(column.top, top);
        }

        /** Raises the column's top to {@code top} (exclusive), filling with air. */
        private void grow(int top) {
            if (top <= column.top) {
                return;
            }
            int size = top - column.bottom;
            if (column.blocks.length < size) {
                column.blocks = Arrays.copyOf(column.blocks, Math.max(size, column.blocks.length * 2));
            }
            Arrays.fill(column.blocks, column.top - column.bottom, size, Blocks.AIR.defaultBlockState());
            column.top = top;
        }
    }

    /** The game's own rule objects on one pass, for the parts of a rule set {@link SurfaceProgram} does not know. */
    private final class GameRules {
        private final Pass pass;
        private final MaterialRuleContext context;
        private final List<RuleEvaluator> rules = new ArrayList<>();
        private final List<ConditionEvaluator> conditions = new ArrayList<>();

        GameRules(Pass pass) {
            this.pass = pass;
            // The volume only says what the context may fill ahead of time; a column is answered one value at a time.
            this.context = new MaterialRuleContext(system, sampler.randomState(),
                    new DensityVolume(1, 1, 1, pass.columnX, sampler.minY(), pass.columnZ), sampler.samplers(),
                    pos -> pass.exactBiomes ? pass.biomeView.dense(pos.getX(), pos.getY(), pos.getZ()) : pass.columnBiome,
                    VanillaSurface.this.context, null);
            for (MaterialRule rule : pass.program.foreignRules) {
                rules.add(rule.compile(context));
            }
            for (MaterialCondition condition : pass.program.foreignConditions) {
                conditions.add(condition.compile(context));
            }
        }

        /** Hands the column to the rules, with the height differences the {@code steep} rule compares inside its chunk. */
        void column(int x, int z) {
            Heights heights = pass.heights;
            int chunkX = x & ~15;
            int chunkZ = z & ~15;
            int localX = x & 15;
            int localZ = z & 15;
            context.updateXZ(x, z,
                    heights.at(chunkX | Math.min(localX + 1, 15), z) - heights.at(chunkX | Math.max(localX - 1, 0), z),
                    heights.at(x, chunkZ | Math.min(localZ + 1, 15)) - heights.at(x, chunkZ | Math.max(localZ - 1, 0)));
        }
    }
}
