package com.pockyl.dhturbo.network;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import com.pockyl.dhturbo.surface.TerrainCheck;

import java.util.Map;

/**
 * Server -> client, before {@link WorldgenInfoPayload}: the real terrain of each shared level at a few dozen places. A
 * client whose settings differ from the server's (a mod changed surface rules while the server started) checks its own
 * terrain against them instead of giving up. A channel of its own, so either side may be older than the other.
 */
public record TerrainSamplesPayload(Map<ResourceKey<Level>, TerrainCheck.Reference> levels) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeMap(levels, FriendlyByteBuf::writeResourceKey, (out, reference) -> reference.write(out));
    }

    public static TerrainSamplesPayload decode(FriendlyByteBuf buffer) {
        return new TerrainSamplesPayload(buffer.readMap(in -> in.readResourceKey(Registries.DIMENSION), TerrainCheck.Reference::read));
    }
}
