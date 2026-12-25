package com.pockyl.dhturbo.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.pockyl.dhturbo.client.FrameWatch;

/** Frame times for the generator: Fabric has no event around a whole frame, with the wait for the screen in it. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "runTick", at = @At("TAIL"), require = 0)
    private void dhturbo$frameEnded(boolean renderLevel, CallbackInfo callback) {
        FrameWatch.frameEnded((Minecraft) (Object) this);
    }
}
