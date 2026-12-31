package io.github.kotselidis.voxelflow.mod.mixin;

import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The lava of a volcano sets nothing on fire, since that could not be undone. */
@Mixin(LavaFluid.class)
abstract class LavaFluidMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void voxelflow$leaveToTheVolcano(ServerLevel level, BlockPos pos, FluidState fluid, RandomSource random, CallbackInfo info) {
        if (VoxelFlowMod.isVolcanic(level, pos)) {
            info.cancel();
        }
    }
}
