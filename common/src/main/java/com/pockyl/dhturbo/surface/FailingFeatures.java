package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import com.pockyl.dhturbo.DhTurbo;

import org.jetbrains.annotations.Nullable;

/**
 * Features that threw on a virtual level (mostly modded ones calling something it cannot answer). One that has never
 * worked there is left out after a few tries instead of failing in every chunk of the horizon, and in patches of
 * flowers or grass for every try; one that has placed something there is kept, and only its failed spots stay empty.
 */
public final class FailingFeatures {
    /** Failures before a feature that never placed anything on the virtual level is left out. */
    static final int TRIES = 8;
    private static final int MAX_REPORTS = 20;
    private static final Object LOCK = new Object();
    /**
     * By identity: features are records whose hash walks the whole configuration. Copied on write, so the lookup every
     * placement makes takes no lock; only features that failed or are {@link #hooked} are in it.
     */
    private static volatile Reference2ObjectMap<PlacedFeature, Record> known = Reference2ObjectMaps.emptyMap();
    private static int reports;

    private FailingFeatures() {
    }

    /** The world is closed: its features must not stay in memory. */
    public static void forget() {
        known = Reference2ObjectMaps.emptyMap();
    }

    /** What is known about a feature that failed; racy counts are fine, they only decide when to give up. */
    static final class Record {
        private volatile int failures;
        private volatile boolean worked;
        private volatile boolean hooked;

        boolean leftOut() {
            return !worked && failures >= TRIES;
        }

        void worked() {
            if (!worked) {
                worked = true;
            }
        }
    }

    /** The record of a feature that failed before, or null. */
    @Nullable
    static Record get(PlacedFeature feature) {
        return known.get(feature);
    }

    /**
     * Whether another mod's hook in front of the feature needs the real level, while the feature itself works without it
     * ({@code Placements}).
     */
    static boolean hooked(PlacedFeature feature) {
        Record record = known.get(feature);
        return record != null && record.hooked;
    }

    static void foundHooked(PlacedFeature feature) {
        synchronized (LOCK) {
            Record record = known.get(feature);
            if (record == null) {
                record = add(feature);
            }
            record.hooked = true;
        }
    }

    /** Only under the lock. */
    private static Record add(PlacedFeature feature) {
        Reference2ObjectOpenHashMap<PlacedFeature, Record> copy = new Reference2ObjectOpenHashMap<>(known);
        Record record = new Record();
        copy.put(feature, record);
        known = copy;
        return record;
    }

    static void failed(PlacedFeature feature, RegistryAccess registries, RuntimeException e) {
        Record record = known.get(feature);
        if (record == null) {
            boolean report = false;
            synchronized (LOCK) {
                record = known.get(feature);
                if (record == null) {
                    record = add(feature);
                    report = reports++ < MAX_REPORTS;
                }
            }
            if (report) {
                DhTurbo.LOGGER.info("Feature {} failed on the virtual level; skipped there, and left out of distant terrain "
                        + "if it never works there", name(feature, registries), e);
            }
        }
        record.failures++;
    }

    /** The feature's key, or for one defined inside another (a patch's flower) the kind of feature it is. */
    private static String name(PlacedFeature feature, RegistryAccess registries) {
        ResourceLocation key = registries.registry(Registries.PLACED_FEATURE)
                .map(registry -> registry.getKey(feature))
                .orElse(null);
        return key != null ? key.toString() : "inline " + BuiltInRegistries.FEATURE.getKey(feature.feature().value().feature());
    }
}
