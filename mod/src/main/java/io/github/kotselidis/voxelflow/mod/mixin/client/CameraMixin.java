package io.github.kotselidis.voxelflow.mod.mixin.client;

import io.github.kotselidis.voxelflow.mod.client.CameraWork;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the show and whoever steers a whirlwind have the camera. */
@Mixin(Camera.class)
abstract class CameraMixin {
    @Inject(method = "update", at = @At("HEAD"))
    private void voxelflow$moveCamera(DeltaTracker deltaTracker, CallbackInfo info) {
        CameraWork.frame(deltaTracker.getGameTimeDeltaPartialTick(true));
    }
}
