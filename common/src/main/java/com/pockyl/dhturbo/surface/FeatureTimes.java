package com.pockyl.dhturbo.surface;

import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import com.pockyl.dhturbo.DhTurbo;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Developer switch {@code -Ddhturbo.featureTimes=true}: time spent per placed feature replayed on virtual levels. */
public final class FeatureTimes {
    private static final boolean ON = Boolean.getBoolean(DhTurbo.MOD_ID + ".featureTimes");
    private static final int SHOWN = 15;
    private static final Map<String, LongAdder> TIMES = new ConcurrentHashMap<>();

    private FeatureTimes() {
    }

    /** The clock before a feature, or 0 with the switch off. */
    static long start() {
        return ON ? System.nanoTime() : 0L;
    }

    static void stop(PlacedFeature feature, RegistryAccess registries, long start) {
        if (ON) {
            String name = String.valueOf(registries.registryOrThrow(Registries.PLACED_FEATURE).getKey(feature));
            TIMES.computeIfAbsent(name, key -> new LongAdder()).add(System.nanoTime() - start);
        }
    }

    /** The placed features that took the most time since the start; empty with the switch off. */
    public static String report() {
        long total = TIMES.values().stream().mapToLong(LongAdder::sum).sum();
        if (total == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "features %.0f s:", total / 1e9));
        TIMES.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().sum(), a.getValue().sum())).limit(SHOWN)
                .forEach(e -> out.append(String.format(Locale.ROOT, " %s %.1f%%;", e.getKey(), 100.0 * e.getValue().sum() / total)));
        return out.toString();
    }
}
