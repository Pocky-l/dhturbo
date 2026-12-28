package com.pockyl.dhturbo.client;

/** Only affects DH's cave-culling extension, never a real solid or liquid span. */
public final class IslandGap {
    private IslandGap() {}

    public static boolean preserve(int existingBottom, int currentTop) {
        // Two or more missing sections between rendered spans are not contiguous.
        return existingBottom - currentTop >= 32;
    }
}
