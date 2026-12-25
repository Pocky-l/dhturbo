package com.pockyl.dhturbo.network;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.surface.TerrainCheck;

import java.util.HashMap;
import java.util.Map;

import io.netty.buffer.ByteBuf;

/**
 * Server -> client, before {@link WorldgenInfoPayload}: the real terrain of each shared level at a few dozen places. A
 * client whose settings differ from the server's (a mod changed surface rules while the server started) checks its own
 * terrain against them instead of giving up. A payload of its own, so either side may be older than the other.
 */
public record TerrainSamplesPayload(Map<ResourceKey<Level>, TerrainCheck.Reference> levels) implements CustomPacketPayload {
    public static final Type<TerrainSamplesPayload> TYPE = new Type<>(DhTurbo.id("terrain_samples"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TerrainSamplesPayload> STREAM_CODEC =
            ByteBufCodecs.<ByteBuf, ResourceKey<Level>, TerrainCheck.Reference, Map<ResourceKey<Level>, TerrainCheck.Reference>>map(
                            HashMap::new, ResourceKey.streamCodec(Registries.DIMENSION), TerrainCheck.Reference.STREAM_CODEC)
                    .map(TerrainSamplesPayload::new, TerrainSamplesPayload::levels).cast();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
