package io.github.kotselidis.voxelflow.mod.mixin.client;

import io.github.kotselidis.voxelflow.mod.client.CameraWork;
import io.github.kotselidis.voxelflow.mod.client.Looks;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Asks for the cinematic look along with whatever effects the game itself wants, and leaves out the hands while the camera is elsewhere. */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Shadow
    @Final
    private List<Identifier> requestedPostEffects;

    @Inject(method = "update", at = @At("TAIL"))
    private void voxelflow$addLook(DeltaTracker deltaTracker, CallbackInfo info) {
        if (Looks.isOn()) {
            requestedPostEffects.add(Looks.CINEMATIC);
        }
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void voxelflow$hideHands(CallbackInfo info) {
        if (CameraWork.isTaken()) {
            info.cancel();
        }
    }
}
