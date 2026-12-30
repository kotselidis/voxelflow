package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.WhirlwindPath;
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
 * A TornadoVM that wanders round the village, or that a player steers. It harms nobody, but villagers do not know that.
 * When it wanders, its place depends on the game time alone, so every player sees it in the same spot without being
 * told again.
 *
 * @param pilot the id of the player who steers it, or -1
 */
public record Whirlwind(double x, double z, long from, int ticks, long seed, int pilot) implements CustomPacketPayload {
    public static final Type<Whirlwind> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "whirlwind"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Whirlwind> CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Whirlwind::x, ByteBufCodecs.DOUBLE, Whirlwind::z,
            ByteBufCodecs.VAR_LONG, Whirlwind::from, ByteBufCodecs.VAR_INT, Whirlwind::ticks,
            ByteBufCodecs.LONG, Whirlwind::seed, ByteBufCodecs.VAR_INT, Whirlwind::pilot, Whirlwind::new);
    /** Takes the last one away. */
    static final Whirlwind NONE = new Whirlwind(0, 0, 0, 0, 0);
    static final int TICKS = 20 * 90;
    private static final double GROWING = 20 * 7;
    /** Nobody wants to wait before they can steer. */
    private static final double GROWING_STEERED = 20 * 2.5;

    /** One that wanders. */
    public Whirlwind(double x, double z, long from, int ticks, long seed) {
        this(x, z, from, ticks, seed, -1);
    }

    public boolean isSteered() {
        return pilot >= 0;
    }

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

    /** Where it touches the ground when it wanders; y is not set. */
    public Vec3 place(double time) {
        WhirlwindPath path = new WhirlwindPath(seed);
        double seconds = (time - from) / 20;
        return new Vec3(x + path.x(seconds), 0, z + path.z(seconds));
    }

    /** 0 when it is not there, 1 at full strength. */
    public double strength(double time) {
        double age = time - from;
        double t = Math.clamp(Math.min(age, ticks - age) / (isSteered() ? GROWING_STEERED : GROWING), 0, 1);
        return t * t * (3 - 2 * t);
    }

    @Override
    public Type<Whirlwind> type() {
        return TYPE;
    }
}
