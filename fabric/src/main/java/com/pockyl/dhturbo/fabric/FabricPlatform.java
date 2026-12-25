package com.pockyl.dhturbo.fabric;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.impl.biome.MultiNoiseSamplerHooks;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.validation.DirectoryValidator;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.platform.Platform;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.function.Consumer;

/** {@link Platform} on Fabric. */
public final class FabricPlatform implements Platform {
    /** Fabric has no getter for it, so the server is remembered from its lifecycle. */
    @Nullable
    private volatile MinecraftServer server;

    public FabricPlatform() {
        ServerLifecycleEvents.SERVER_STARTING.register(starting -> server = starting);
        ServerLifecycleEvents.SERVER_STOPPED.register(stopped -> server = null);
    }

    @Nullable
    @Override
    public MinecraftServer currentServer() {
        return server;
    }

    @Override
    public List<RegistryDataLoader.RegistryData<?>> worldgenRegistries() {
        return DynamicRegistries.getDynamicRegistries();
    }

    /** Fabric adds the mods' packs only to repositories with a world folder; this one stays empty. */
    @Override
    public PackRepository dataPacks() {
        try {
            return ServerPacksSource.createPackRepository(Files.createTempDirectory(DhTurbo.MOD_ID), new DirectoryValidator(path -> true));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Fabric's mod packs are all required. */
    @Override
    public boolean isModDataPack(String packId) {
        return false;
    }

    /** Only NeoForge lets a piece say this; here the game's own pieces are all there is. */
    @Nullable
    @Override
    public PieceBeard pieceBeard(StructurePiece piece) {
        return null;
    }

    /** Fabric API picks the End's biomes with a noise of its own, seeded through the sampler; without the seed it throws. */
    @Override
    public void copyClimateSeed(Climate.Sampler world, Climate.Sampler ours) {
        try {
            if ((Object) world instanceof MultiNoiseSamplerHooks from && (Object) ours instanceof MultiNoiseSamplerHooks to) {
                to.fabric_setSeed(from.fabric_getSeed());
            }
        } catch (RuntimeException | LinkageError e) {
            // Not API: another version may do it differently, and most worlds never ask.
            DhTurbo.LOGGER.debug("No seed for Fabric API's biomes in the End", e);
        }
    }

    @Override
    public boolean hasChannel(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        return ServerPlayNetworking.canSend(player, type);
    }

    @Override
    public void send(ServerPlayer player, CustomPacketPayload payload) {
        ServerPlayNetworking.send(player, payload);
    }

    @Override
    public void onServerStarted(Consumer<MinecraftServer> listener) {
        ServerLifecycleEvents.SERVER_STARTED.register(listener::accept);
    }

    @Override
    public void onServerStopped(Runnable listener) {
        ServerLifecycleEvents.SERVER_STOPPED.register(stopped -> listener.run());
    }

    @Override
    public void onPlayerJoined(Consumer<ServerPlayer> listener) {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, joined) -> listener.accept(handler.player));
    }

    @Override
    public void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> listener.accept(dispatcher));
    }
}
