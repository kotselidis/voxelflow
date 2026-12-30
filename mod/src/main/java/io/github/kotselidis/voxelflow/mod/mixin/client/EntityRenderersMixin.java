package io.github.kotselidis.voxelflow.mod.mixin.client;

import io.github.kotselidis.voxelflow.mod.client.LivelyRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.core.Registry;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The game draws every kind of creature in one way only, so this has to come first. */
@Mixin(EntityRenderers.class)
abstract class EntityRenderersMixin {
    @ModifyVariable(method = "register", at = @At("HEAD"), argsOnly = true)
    private static EntityRendererProvider<?> voxelflow$drawVillagers(EntityRendererProvider<?> renderer, Registry<?> registry, EntityType<?> type) {
        return type == EntityTypes.VILLAGER && LivelyRenderer.isWanted() ? LivelyRenderer.PROVIDER : renderer;
    }
}
