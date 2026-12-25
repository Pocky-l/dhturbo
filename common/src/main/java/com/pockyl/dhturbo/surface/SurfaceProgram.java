package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.material.condition.AbovePreliminarySurfaceCondition;
import net.minecraft.world.level.levelgen.material.condition.BiomeCondition;
import net.minecraft.world.level.levelgen.material.condition.HoleCondition;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.condition.NoiseThresholdCondition;
import net.minecraft.world.level.levelgen.material.condition.NotCondition;
import net.minecraft.world.level.levelgen.material.condition.SteepCondition;
import net.minecraft.world.level.levelgen.material.condition.StoneDepthCondition;
import net.minecraft.world.level.levelgen.material.condition.TemperatureCondition;
import net.minecraft.world.level.levelgen.material.condition.VerticalGradientCondition;
import net.minecraft.world.level.levelgen.material.condition.WaterCondition;
import net.minecraft.world.level.levelgen.material.condition.YCondition;
import net.minecraft.world.level.levelgen.material.rule.BandlandsRule;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;
import net.minecraft.world.level.levelgen.placement.CaveSurface;
import net.minecraft.world.level.levelgen.synth.Noise;

import com.pockyl.dhturbo.compat.ModSurfaceRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * A world's material rules translated into one flat list of tests per biome, run by {@link SurfaceRun}.
 * <p>
 * The game walks a tree of rule objects for every block, asking the block's biome dozens of times. Here every biome gets
 * its own program: the biome tests are answered while it is built, so the branches of all other biomes are gone, and
 * what is left is a chain of comparisons with jumps, without objects or garbage. Every condition is a pure function of
 * the block, so neither the order of the remaining tests nor skipping the unneeded ones changes the block that comes out.
 * <p>
 * Rules and conditions of mods this class does not know stay the game's own objects ({@link #FOREIGN_RULE},
 * {@link #FOREIGN_CONDITION}): the runner calls them with the game's rule context.
 * <p>
 * Immutable apart from the cache of programs; shared by all threads.
 */
final class SurfaceProgram {
    /** Ints of one instruction: operation, three operands, where to go on when it holds and when it does not. */
    static final int STRIDE = 6;

    /** Ends with the block state {@code a} (-1: no rule applies). */
    static final int RETURN = 0;
    /** Ends with the badlands clay band of the block. */
    static final int BAND = 1;
    /** Stone depth from above: offset {@code a}, plus the surface depth if {@code b}, secondary range {@code c}. */
    static final int DEPTH_ABOVE = 2;
    /** Stone depth from below, operands as {@link #DEPTH_ABOVE}. */
    static final int DEPTH_BELOW = 3;
    /** Noise {@code a} within limits {@code b}. */
    static final int NOISE = 4;
    static final int HOLE = 5;
    static final int STEEP = 6;
    static final int TEMPERATURE = 7;
    static final int ABOVE_PRELIMINARY = 8;
    /** Water: offset {@code a}, surface depth multiplier {@code b}, adding the stone depth if {@code c}. */
    static final int WATER = 9;
    /** Height at least {@code a}, multiplier and stone depth as {@link #WATER}. */
    static final int Y_ABOVE = 10;
    /** Random gradient {@code a}. */
    static final int GRADIENT = 11;
    static final int FOREIGN_CONDITION = 12;
    /** Ends with the block of the game's own rule {@code a}, or goes on when it has none. */
    static final int FOREIGN_RULE = 13;
    /** As {@link #NOISE}, sampled at the height of the block instead of zero. */
    static final int NOISE_3D = 14;

    /** A rule or condition as this class reads it; the biome tests still open. */
    private sealed interface Rule {
    }

    private record Block(int state) implements Rule {
    }

    private record Bands() implements Rule {
    }

    private record Sequence(List<Rule> rules) implements Rule {
    }

    private record Test(Condition condition, Rule rule) implements Rule {
    }

    private record ForeignRule(int index) implements Rule {
    }

    /** Rules per biome namespace, tried before the base rules. */
    private record Namespaced(Map<String, Rule> rules, Rule base) implements Rule {
    }

    private sealed interface Condition {
    }

    private record Not(Condition condition) implements Condition {
    }

    /** All of the conditions, or any of them. */
    private record Several(List<Condition> conditions, boolean all) implements Condition {
    }

    private record BiomeIs(Predicate<Holder<Biome>> test) implements Condition {
    }

    private record Check(int operation, int a, int b, int c) implements Condition {
    }

    record Limits(double min, double max) {
    }

    record Gradient(int trueBelow, int falseAbove, PositionalRandomFactory random) {
    }

    /** False when the rule set runs as the game's own objects from the start. */
    final boolean translated;
    private final RandomState randomState;
    private final WorldGenerationContext context;
    private final Rule root;
    private final Map<Holder<Biome>, int[]> programs = new ConcurrentHashMap<>();

    private final List<BlockState> stateList = new ArrayList<>();
    private final List<Noise> noiseList = new ArrayList<>();
    private final List<Limits> limitList = new ArrayList<>();
    private final List<Gradient> gradientList = new ArrayList<>();
    final BlockState[] states;
    final Noise[] noises;
    final Limits[] limits;
    final Gradient[] gradients;
    final List<MaterialRule> foreignRules = new ArrayList<>();
    final List<MaterialCondition> foreignConditions = new ArrayList<>();

    /** @param translate false keeps the whole rule set as the game's own objects */
    SurfaceProgram(MaterialRule source, RandomState randomState, WorldGenerationContext context,
                   boolean translate) {
        this.randomState = randomState;
        this.context = context;
        this.translated = translate;
        this.root = translate ? rule(source) : foreign(source);
        this.states = stateList.toArray(BlockState[]::new);
        this.noises = noiseList.toArray(Noise[]::new);
        this.limits = limitList.toArray(Limits[]::new);
        this.gradients = gradientList.toArray(Gradient[]::new);
    }

    /** The program of a biome; its first int is the instruction to start with. */
    int[] of(Holder<Biome> biome) {
        int[] program = programs.get(biome);
        if (program == null) {
            program = new Assembler(biome).assemble(root);
            programs.put(biome, program);
        }
        return program;
    }

    /** Whether every rule and condition was understood (nothing of the rule set runs as the game's own objects). */
    boolean complete() {
        return foreignRules.isEmpty() && foreignConditions.isEmpty();
    }

    private Rule rule(MaterialRule source) {
        if (source instanceof MaterialRule.HolderHolder(Holder<MaterialRule> holder)) {
            return rule(holder.value());
        }
        if (source instanceof BlockRule block) {
            return new Block(index(stateList, block.resultState()));
        }
        if (source instanceof BandlandsRule) {
            return new Bands();
        }
        if (source instanceof SequenceRule sequence) {
            return new Sequence(sequence.sequence().stream().map(this::rule).toList());
        }
        if (source instanceof ConditionRule test) {
            return new Test(condition(test.ifTrue()), rule(test.thenRun()));
        }
        List<MaterialRule> modSequence = ModSurfaceRules.sequence(source);
        if (modSequence != null) {
            return new Sequence(modSequence.stream().map(this::rule).toList());
        }
        ModSurfaceRules.Namespaced namespaced = ModSurfaceRules.namespaced(source);
        if (namespaced != null) {
            Map<String, Rule> rules = new HashMap<>();
            namespaced.rules().forEach((namespace, rule) -> rules.put(namespace, rule(rule)));
            return new Namespaced(rules, rule(namespaced.base()));
        }
        return foreign(source);
    }

    private Rule foreign(MaterialRule source) {
        foreignRules.add(source);
        return new ForeignRule(foreignRules.size() - 1);
    }

    private Condition condition(MaterialCondition source) {
        if (source instanceof MaterialCondition.HolderHolder(Holder<MaterialCondition> holder)) {
            return condition(holder.value());
        }
        if (source instanceof NotCondition not) {
            return new Not(condition(not.target()));
        }
        if (source instanceof BiomeCondition biome) {
            return new BiomeIs(holder -> biome.biomes().contains(holder));
        }
        if (source instanceof StoneDepthCondition depth) {
            return new Check(depth.surfaceType() == CaveSurface.CEILING ? DEPTH_BELOW : DEPTH_ABOVE, depth.offset(),
                    depth.addSurfaceDepth() ? 1 : 0, depth.secondaryDepthRange());
        }
        if (source instanceof NoiseThresholdCondition noise) {
            return new Check(noise.is3d() ? NOISE_3D : NOISE, index(noiseList, randomState.getOrCreateNoise(noise.noise())),
                    index(limitList, new Limits(noise.minThreshold(), noise.maxThreshold())), 0);
        }
        if (source instanceof WaterCondition water) {
            return new Check(WATER, water.offset(), water.surfaceDepthMultiplier(), water.addStoneDepth() ? 1 : 0);
        }
        if (source instanceof YCondition above) {
            return new Check(Y_ABOVE, above.anchor().resolveY(context), above.surfaceDepthMultiplier(),
                    above.addStoneDepth() ? 1 : 0);
        }
        if (source instanceof VerticalGradientCondition gradient) {
            return new Check(GRADIENT, index(gradientList, new Gradient(gradient.trueAtAndBelow().resolveY(context),
                    gradient.falseAtAndAbove().resolveY(context),
                    randomState.getOrCreateRandomFactory(gradient.randomName()))), 0, 0);
        }
        if (source instanceof HoleCondition) {
            return new Check(HOLE, 0, 0, 0);
        }
        if (source instanceof SteepCondition) {
            return new Check(STEEP, 0, 0, 0);
        }
        if (source instanceof TemperatureCondition) {
            return new Check(TEMPERATURE, 0, 0, 0);
        }
        if (source instanceof AbovePreliminarySurfaceCondition) {
            return new Check(ABOVE_PRELIMINARY, 0, 0, 0);
        }
        List<MaterialCondition> several = ModSurfaceRules.allOf(source);
        boolean all = several != null;
        if (!all) {
            several = ModSurfaceRules.anyOf(source);
        }
        if (several != null) {
            return new Several(several.stream().map(this::condition).toList(), all);
        }
        Predicate<Holder<Biome>> biomes = ModSurfaceRules.biomes(source);
        if (biomes != null) {
            return new BiomeIs(biomes);
        }
        foreignConditions.add(source);
        return new Check(FOREIGN_CONDITION, foreignConditions.size() - 1, 0, 0);
    }

    private static <T> int index(List<T> list, T value) {
        int index = list.indexOf(value);
        if (index < 0) {
            list.add(value);
            index = list.size() - 1;
        }
        return index;
    }

    /** Builds the program of one biome from its end: an instruction needs the places it continues at. */
    private static final class Assembler {
        private final Holder<Biome> biome;
        private final IntArrayList code = new IntArrayList();
        /** Instructions by content: branches that end up the same are the same instruction, and tests before them vanish. */
        private final Map<List<Integer>, Integer> known = new HashMap<>();

        Assembler(Holder<Biome> biome) {
            this.biome = biome;
            code.add(0);
        }

        int[] assemble(Rule root) {
            int nothing = emit(RETURN, -1, 0, 0, 0, 0);
            code.set(0, rule(root, nothing));
            return code.toIntArray();
        }

        /** @param next where to go on when the rule has no block */
        private int rule(Rule rule, int next) {
            return switch (rule) {
                case Block block -> emit(RETURN, block.state, 0, 0, 0, 0);
                case Bands ignored -> emit(BAND, 0, 0, 0, next, next);
                case Sequence sequence -> {
                    int at = next;
                    for (int i = sequence.rules.size() - 1; i >= 0; i--) {
                        at = rule(sequence.rules.get(i), at);
                    }
                    yield at;
                }
                case Test test -> condition(test.condition, rule(test.rule, next), next);
                case ForeignRule foreign -> emit(FOREIGN_RULE, foreign.index, 0, 0, next, next);
                case Namespaced namespaced -> {
                    int base = rule(namespaced.base, next);
                    Rule own = biome.unwrapKey().map(key -> namespaced.rules.get(key.identifier().getNamespace())).orElse(null);
                    yield own == null ? base : rule(own, base);
                }
            };
        }

        private int condition(Condition condition, int holds, int fails) {
            return switch (condition) {
                case Not not -> condition(not.condition, fails, holds);
                case Several several -> {
                    int at = several.all ? holds : fails;
                    for (int i = several.conditions.size() - 1; i >= 0; i--) {
                        at = several.all ? condition(several.conditions.get(i), at, fails)
                                : condition(several.conditions.get(i), holds, at);
                    }
                    yield at;
                }
                case BiomeIs is -> is.test.test(biome) ? holds : fails;
                case Check check -> {
                    // The answer is known already where the same test follows.
                    while (same(check, holds)) {
                        holds = code.getInt(holds + 4);
                    }
                    while (same(check, fails)) {
                        fails = code.getInt(fails + 5);
                    }
                    yield holds == fails ? holds : emit(check.operation, check.a, check.b, check.c, holds, fails);
                }
            };
        }

        private boolean same(Check check, int at) {
            return code.getInt(at) == check.operation && code.getInt(at + 1) == check.a && code.getInt(at + 2) == check.b
                    && code.getInt(at + 3) == check.c;
        }

        private int emit(int operation, int a, int b, int c, int holds, int fails) {
            return known.computeIfAbsent(List.of(operation, a, b, c, holds, fails), key -> {
                int at = code.size();
                key.forEach(value -> code.add(value.intValue()));
                return at;
            });
        }
    }
}
