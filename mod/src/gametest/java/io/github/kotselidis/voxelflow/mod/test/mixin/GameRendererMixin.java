package io.github.kotselidis.voxelflow.mod.test.mixin;

import io.github.kotselidis.voxelflow.mod.test.FrameRecorder;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "render()V", at = @At("RETURN"))
    private void voxelflow$frameFinished(CallbackInfo info) {
        FrameRecorder.frameFinished((GameRenderer) (Object) this);
    }
}
