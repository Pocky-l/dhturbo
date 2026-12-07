package com.pockyl.dhturbo.terrain;

/**
 * Describes what a {@link TerrainBackend} implementation supports at runtime.
 */
public record BackendCapabilities(
        String name,
        boolean supportsBatching,
        boolean supportsOpenCl,
        boolean supportsMultipleSurfaces,
        boolean supportsExposedCaves
) {
    public static BackendCapabilities cpuDefault() {
        return new BackendCapabilities("cpu", true, false, true, true);
    }

    public static BackendCapabilities openCl(boolean multipleSurfaces) {
        return new BackendCapabilities("opencl", true, true, multipleSurfaces, true);
    }
}
