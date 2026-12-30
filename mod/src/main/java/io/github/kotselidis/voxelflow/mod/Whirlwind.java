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
import net.minecraft.world.phys.Vec3;

/**
 * A TornadoVM that circles the village. It is only a picture, and harms nobody. Its place depends on the game time
 * alone, so every player sees it in the same spot without being told again.
 */
public record Whirlwind(double x, double z, long from, int ticks) implements CustomPacketPayload {
    public static final Type<Whirlwind> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "whirlwind"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Whirlwind> CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Whirlwind::x, ByteBufCodecs.DOUBLE, Whirlwind::z,
            ByteBufCodecs.VAR_LONG, Whirlwind::from, ByteBufCodecs.VAR_INT, Whirlwind::ticks, Whirlwind::new);
    static final int TICKS = 20 * 90;
    private static final double RADIUS = 54;
    private static final double TICKS_AROUND = 20 * 100;
    private static final double GROWING = 20 * 7;

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    /** Sent to everyone near; without any time left, it takes the last one away. */
    void send(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (ServerPlayNetworking.canSend(player, TYPE)) {
                ServerPlayNetworking.send(player, this);
            }
        }
    }

    /** Where it touches the ground; y is not set. */
    public Vec3 place(double time) {
        double angle = -2.2 + (time - from) / TICKS_AROUND * 2 * Math.PI;
        double wobble = RADIUS + 6 * Math.sin(angle * 5);
        return new Vec3(x + wobble * Math.cos(angle), 0, z + wobble * Math.sin(angle));
    }

    /** 0 when it is not there, 1 at full strength. */
    public double strength(double time) {
        double age = time - from;
        double t = Math.clamp(Math.min(age, ticks - age) / GROWING, 0, 1);
        return t * t * (3 - 2 * t);
    }

    @Override
    public Type<Whirlwind> type() {
        return TYPE;
    }
}
