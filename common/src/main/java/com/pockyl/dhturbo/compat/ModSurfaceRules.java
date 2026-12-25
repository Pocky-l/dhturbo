package com.pockyl.dhturbo.compat;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.SurfaceRules;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Reads the surface rules and conditions world generation libraries wrap around everybody else's: TerraBlender (a rule
 * set per biome namespace) and Lithostitched (merged and referenced rules, lists of conditions, biome sets). They sit at
 * the root of the rule set, so without them no world with a biome mod could use {@code SurfaceProgram}. Reflection
 * only, by class and record component names; null for anything that looks different.
 */
public final class ModSurfaceRules {
    private static final String TERRABLENDER = "terrablender.";
    private static final String LITHOSTITCHED = "dev.worldgen.lithostitched.";

    private ModSurfaceRules() {
    }

    /** TerraBlender's rules: those of the biome's namespace first, then the world's. */
    public record Namespaced(Map<String, SurfaceRules.RuleSource> rules, SurfaceRules.RuleSource base) {
    }

    @Nullable
    public static Namespaced namespaced(SurfaceRules.RuleSource source) {
        if (!is(source, TERRABLENDER, "NamespacedSurfaceRuleSource")
                || !(component(source, "base") instanceof SurfaceRules.RuleSource base)
                || !(component(source, "sources") instanceof Map<?, ?> sources)) {
            return null;
        }
        Map<String, SurfaceRules.RuleSource> rules = new HashMap<>();
        for (Map.Entry<?, ?> entry : sources.entrySet()) {
            if (!(entry.getKey() instanceof String namespace) || !(entry.getValue() instanceof SurfaceRules.RuleSource rule)) {
                return null;
            }
            rules.put(namespace, rule);
        }
        return new Namespaced(rules, base);
    }

    /** Rules of a Lithostitched source that are tried one after another. */
    @Nullable
    public static List<SurfaceRules.RuleSource> sequence(SurfaceRules.RuleSource source) {
        return is(source, LITHOSTITCHED, "TransientMergedRule") || is(source, LITHOSTITCHED, "ReferenceRule")
                ? all(component(source, "rules"), SurfaceRules.RuleSource.class) : null;
    }

    @Nullable
    public static List<SurfaceRules.ConditionSource> allOf(SurfaceRules.ConditionSource source) {
        return is(source, LITHOSTITCHED, "AllOfCondition")
                ? all(component(source, "conditions"), SurfaceRules.ConditionSource.class) : null;
    }

    @Nullable
    public static List<SurfaceRules.ConditionSource> anyOf(SurfaceRules.ConditionSource source) {
        return is(source, LITHOSTITCHED, "AnyOfCondition")
                ? all(component(source, "conditions"), SurfaceRules.ConditionSource.class) : null;
    }

    @Nullable
    @SuppressWarnings("unchecked")
    public static Predicate<Holder<Biome>> biomes(SurfaceRules.ConditionSource source) {
        return is(source, LITHOSTITCHED, "BiomeCondition") && component(source, "biomes") instanceof HolderSet<?> biomes
                ? ((HolderSet<Biome>) biomes)::contains : null;
    }

    private static boolean is(Object source, String mod, String name) {
        Class<?> type = source.getClass();
        return type.getSimpleName().equals(name) && type.getName().startsWith(mod);
    }

    @Nullable
    private static Object component(Object source, String name) {
        try {
            return source.getClass().getMethod(name).invoke(source);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** The elements of a list or holder set, or null when one of them is something else. */
    @Nullable
    private static <T> List<T> all(@Nullable Object elements, Class<T> type) {
        if (!(elements instanceof Iterable<?> iterable)) {
            return null;
        }
        List<T> all = new ArrayList<>();
        for (Object element : iterable) {
            Object value = element instanceof Holder<?> holder ? holder.value() : element;
            if (!type.isInstance(value)) {
                return null;
            }
            all.add(type.cast(value));
        }
        return all;
    }
}
