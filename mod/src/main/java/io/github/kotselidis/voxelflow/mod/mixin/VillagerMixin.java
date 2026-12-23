package io.github.kotselidis.voxelflow.mod.mixin;

import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A villager walking with a crowd puts its own plans on hold. Making them takes most of a big crowd's time. */
@Mixin(Villager.class)
abstract class VillagerMixin {
    @Inject(method = "customServerAiStep", at = @At("HEAD"), cancellable = true)
    private void voxelflow$walkWithTheCrowd(ServerLevel level, CallbackInfo info) {
        if (VoxelFlowMod.isWalkingWithCrowd((Villager) (Object) this)) {
            info.cancel();
        }
    }
}
