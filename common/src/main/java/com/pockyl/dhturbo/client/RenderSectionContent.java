package com.pockyl.dhturbo.client;

/**
 * Added to Distant Horizons' {@code LodRenderSection} by {@code LodRenderSectionMixin}: how much geometry the section
 * was last built with, so the quad tree can tell an empty section from one with terrain.
 */
public interface RenderSectionContent {
    /** Quads of the last build, or -1 when the section has not been built yet. */
    int dhturbo$quads();

    /** Built empty although its terrain is generated: void, as around the End islands. */
    boolean dhturbo$generatedEmpty();

    /** Every column had data when it was built. DH fills coarse sections from finer ones, so they can have a corner only. */
    boolean dhturbo$complete();
}
