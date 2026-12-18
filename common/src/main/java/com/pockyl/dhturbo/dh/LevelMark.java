package com.pockyl.dhturbo.dh;

/**
 * Added to Distant Horizons' {@code FullDataSourceV2} by {@code FullDataSourceV2Mixin}: a data source does not know its
 * level, so {@code FullDataSourceProviderV2LevelMixin} marks each one its provider loads.
 */
public interface LevelMark {
    /** Whether DH Turbo draws the level this data source was loaded for ({@link DhIntegration#draws}). */
    void dhturbo$markDrawn(boolean drawn);
}
