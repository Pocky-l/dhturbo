package com.pockyl.dhturbo.compat;

import java.lang.reflect.Method;

/**
 * Optional runtime bridge to {@code dev.branched.api.lod.BranchedLodProvider}.
 * Zero compile-time dependency on Branched; degrades gracefully when Branched is absent.
 */
public final class BranchedIntegrationBridge {
    private static final boolean AVAILABLE;
    private static final Object DEFAULT_PROVIDER;

    static {
        boolean ok = false;
        Object provider = null;
        try {
            Class<?> api = Class.forName("dev.branched.api.lod.BranchedLodProvider");
            Method getDefault = api.getMethod("getDefault");
            provider = getDefault.invoke(null);
            ok = provider != null;
        } catch (Throwable ignored) {
        }
        AVAILABLE = ok;
        DEFAULT_PROVIDER = provider;
    }

    private BranchedIntegrationBridge() {
    }

    public static boolean isAvailable() {
        return AVAILABLE;
    }

    public static Object provider() {
        return DEFAULT_PROVIDER;
    }
}
