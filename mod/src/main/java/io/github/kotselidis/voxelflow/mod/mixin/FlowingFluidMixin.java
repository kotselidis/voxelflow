package io.github.kotselidis.voxelflow.mod.mixin;

import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The lava of a volcano goes where its simulation says, and nowhere else. */
@Mixin(FlowingFluid.class)
abstract class FlowingFluidMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void voxelflow$leaveToTheVolcano(ServerLevel level, BlockPos pos, BlockState block, FluidState fluid, CallbackInfo info) {
        if (VoxelFlowMod.isVolcanic(level, pos)) {
            info.cancel();
        }
    }
}
