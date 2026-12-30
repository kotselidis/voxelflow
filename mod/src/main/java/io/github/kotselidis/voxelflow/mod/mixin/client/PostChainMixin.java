package io.github.kotselidis.voxelflow.mod.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import io.github.kotselidis.voxelflow.mod.client.Looks;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** The game's own effects only know fixed values; this one needs to know where the camera and the sun are. */
@Mixin(PostChain.class)
abstract class PostChainMixin {
    @Shadow
    @Final
    private Identifier id;
    @Shadow
    @Final
    private List<PostPass> passes;

    @Inject(method = "process", at = @At("HEAD"))
    private void voxelflow$prepareLook(RenderTarget target, GraphicsResourceAllocator allocator, CallbackInfo info) {
        if (id.equals(Looks.CINEMATIC)) {
            Looks.prepare(passes.stream().map(pass -> ((PostPassAccessor) pass).voxelflow$uniforms()).toList());
        }
    }

    @Inject(method = "process", at = @At("RETURN"))
    private void voxelflow$finishLook(RenderTarget target, GraphicsResourceAllocator allocator, CallbackInfo info) {
        if (id.equals(Looks.CINEMATIC)) {
            Looks.finish();
        }
    }
}
