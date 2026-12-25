package com.pockyl.dhturbo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Up to 1.6.8 the config had {@code enabled = true/false} where it now names the generator. The value of a player who
 * switched the mod off becomes the default of the new setting when the old file is read for the last time: loading the file
 * then writes it down and removes the old line.
 */
public final class OldConfig {
    private static final String FILE = DhTurbo.MOD_ID + "-common.toml";

    private OldConfig() {
    }

    static Config.Generator generator(Path configDirectory) {
        Path file = configDirectory.resolve(FILE);
        if (!Files.exists(file)) {
            // A mod pack's defaults, which the loader copies when there is no config yet.
            file = configDirectory.resolveSibling("defaultconfigs").resolve(FILE);
        }
        if (Files.exists(file)) {
            try {
                return generator(Files.readAllLines(file));
            } catch (IOException e) {
                DhTurbo.LOGGER.warn("Could not read {}", file, e);
            }
        }
        return Config.Generator.TURBO;
    }

    /** What the lines of a config file of any version say about the old switch. */
    public static Config.Generator generator(List<String> lines) {
        return lines.stream().anyMatch(line -> line.replace(" ", "").replace("\t", "").startsWith("enabled=false"))
                ? Config.Generator.DISTANT_HORIZONS : Config.Generator.TURBO;
    }
}
