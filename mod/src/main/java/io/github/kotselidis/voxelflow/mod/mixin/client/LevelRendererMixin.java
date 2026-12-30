package io.github.kotselidis.voxelflow.mod.mixin.client;

import io.github.kotselidis.voxelflow.mod.client.Looks;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With improved transparency, rain and clouds leave their depth in the picture, too. Shadows only fall on what is solid. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Inject(method = "executeOit", at = @At("HEAD"))
    private void voxelflow$keepDepth(CallbackInfo info) {
        Looks.keepDepth();
    }
}
