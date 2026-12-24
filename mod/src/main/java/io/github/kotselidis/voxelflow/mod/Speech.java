package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** A line said out loud. Players with the mod hear it; the others only read it. */
public record Speech(int speaker, String text) implements CustomPacketPayload {
    public static final Type<Speech> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "speech"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Speech> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Speech::speaker, ByteBufCodecs.stringUtf8(512), Speech::text, Speech::new);
    private static final double EARSHOT = 48;

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    static void speak(LivingEntity speaker, String text) {
        if (!(speaker.level() instanceof ServerLevel level)) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(speaker) < EARSHOT * EARSHOT && ServerPlayNetworking.canSend(player, TYPE)) {
                ServerPlayNetworking.send(player, new Speech(speaker.getId(), text));
            }
        }
    }

    @Override
    public Type<Speech> type() {
        return TYPE;
    }
}
