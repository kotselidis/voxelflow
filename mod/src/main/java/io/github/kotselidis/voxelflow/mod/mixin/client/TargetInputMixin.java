package io.github.kotselidis.voxelflow.mod.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.kotselidis.voxelflow.mod.client.Looks;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/** Gives the cinematic look the depth of what is solid. */
@Mixin(PostPass.TargetInput.class)
abstract class TargetInputMixin {
    @Shadow
    @Final
    private String samplerName;

    @Inject(method = "texture", at = @At("HEAD"), cancellable = true)
    private void voxelflow$solidDepth(Map<Identifier, ResourceHandle<RenderTarget>> targets, CallbackInfoReturnable<GpuTextureView> info) {
        if (samplerName.equals(Looks.SOLID_DEPTH) && Looks.solidDepth() != null) {
            info.setReturnValue(Looks.solidDepth());
        }
    }
}
