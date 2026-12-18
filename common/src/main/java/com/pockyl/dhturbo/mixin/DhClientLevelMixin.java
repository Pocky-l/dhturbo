package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.level.ClientLevelModule;
import com.seibel.distanthorizons.core.level.DhClientLevel;
import com.seibel.distanthorizons.core.multiplayer.client.ClientNetworkState;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.client.ClientGeneration;
import com.pockyl.dhturbo.client.ClientLevelState;

/**
 * Lets Distant Horizons "generate" in a multiplayer level when DH Turbo can generate it on the client. DH only asks
 * for LODs on a server that runs Distant Horizons; with the server's shared world generation the answers come from
 * {@code ClientTurboQueue} instead.
 */
@Mixin(value = DhClientLevel.class, remap = false)
abstract class DhClientLevelMixin implements ClientLevelState {
    @Unique
    private static volatile boolean dhturbo$broken;
    /** Last answer of {@code shouldDoWorldGen} with its reason, logged on change while debugging. */
    @Unique
    private volatile String dhturbo$lastWorldGen;

    @Shadow
    @Final
    private ClientNetworkState networkState;
    @Shadow
    @Final
    public IClientLevelWrapper levelWrapper;
    @Shadow
    @Final
    public ClientLevelModule clientside;

    /** DH always has a network state on a server; it is ready only once a server running Distant Horizons answered. */
    @Override
    public boolean dhturbo$serverSendsLods() {
        return networkState != null && networkState.isReady();
    }

    @Override
    public boolean dhturbo$generatesHere() {
        return !dhturbo$broken && ClientGeneration.active((DhClientLevel) (Object) this);
    }

    @Inject(method = "shouldDoWorldGen", at = @At("HEAD"), cancellable = true)
    private void dhturbo$generateOnClient(CallbackInfoReturnable<Boolean> callback) {
        if (dhturbo$broken || dhturbo$serverSendsLods()) {
            return;
        }
        try {
            // Same conditions DH uses for downloading: the level the player is in, while LODs are being rendered.
            boolean current = Minecraft.getInstance().level == levelWrapper.getWrappedMcObject();
            boolean rendering = clientside.isRendering();
            boolean active = current && rendering && ClientGeneration.active((DhClientLevel) (Object) this);
            if (active) {
                callback.setReturnValue(true);
            }
            if (DhTurbo.DEBUG) {
                dhturbo$report(active, "client generation: current level " + current + ", rendering " + rendering
                        + ", generator ready " + (current && rendering ? active : "not checked"));
            }
        } catch (Throwable e) {
            dhturbo$broken = true;
            DhTurbo.LOGGER.error("DH Turbo's client generation hook failed and is switched off", e);
        }
    }

    @Inject(method = "shouldDoWorldGen", at = @At("RETURN"))
    private void dhturbo$reportDhWorldGen(CallbackInfoReturnable<Boolean> callback) {
        // Only reached when the HEAD hook left the answer to DH.
        if (DhTurbo.DEBUG && !dhturbo$broken && dhturbo$serverSendsLods()) {
            dhturbo$report(callback.getReturnValueZ(), "the server runs Distant Horizons");
        }
    }

    @Unique
    private void dhturbo$report(boolean worldGen, String reason) {
        String state = worldGen + " (" + reason + ")";
        if (!state.equals(dhturbo$lastWorldGen)) {
            dhturbo$lastWorldGen = state;
            DhTurbo.LOGGER.info("[client gen] {} shouldDoWorldGen: {}", levelWrapper.getDhIdentifier(), state);
        }
    }
}
