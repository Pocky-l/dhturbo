package com.pockyl.dhturbo.compat;

import com.pockyl.dhturbo.platform.Platform;

/**
 * Streams Reflowing carves streams and lakes into finished chunks. To keep other things off them it hooks into every
 * structure start and every block a carver removes, and plans the streams around the place on the spot, which takes
 * seconds where nobody has been. Real chunks need that anyway; distant terrain would plan the streams of the whole horizon
 * while its workers stand still. So its structures go without that hook (a few stand where a stream keeps the real ones
 * away), and its lava lakes are not checked against caves (a few more are drawn that do not exist).
 */
public final class StreamsReflowing {
    public static final boolean INSTALLED = Platform.INSTANCE.isModLoaded("streamsreflowing");

    private StreamsReflowing() {
    }
}
