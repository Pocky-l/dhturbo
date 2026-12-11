package com.pockyl.dhturbo.features;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Contextualized atlas of real-feature tree prototypes (default 32 variants per species/context),
 * replacing single-shape approximations in coarse LODs.
 */
public final class TreePrototypeAtlas {
    public static final int DEFAULT_VARIANTS = 32;
    private final Map<TreePrototypeKey, List<TreePrototype>> variants = new ConcurrentHashMap<>();
    private final int maxVariants;

    public TreePrototypeAtlas(int maxVariants) {
        this.maxVariants = Math.max(1, maxVariants);
    }

    public void register(TreePrototype prototype) {
        variants.compute(prototype.key(), (k, list) -> {
            List<TreePrototype> next = list == null ? new ArrayList<>() : new ArrayList<>(list);
            if (next.size() < maxVariants) {
                next.add(prototype);
            }
            return Collections.unmodifiableList(next);
        });
    }

    public TreePrototype sampleVariant(TreePrototypeKey key, long positionHash) {
        List<TreePrototype> list = variants.get(key);
        if (list == null || list.isEmpty()) {
            return null;
        }
        int idx = Math.floorMod(Long.hashCode(positionHash), list.size());
        return list.get(idx);
    }

    public int keyCount() {
        return variants.size();
    }
}
