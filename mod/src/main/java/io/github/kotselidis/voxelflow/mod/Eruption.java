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

/**
 * What comes out of a volcano besides lava: ash, and glowing rocks when it is violent. Everything depends on the game
 * time alone, so every player sees the same.
 *
 * @param y     of the crater's rim
 * @param width the radius of the crater
 * @param ticks how long, or 0 for none at all
 */
public record Eruption(double x, double y, double z, long from, int ticks, int width, boolean violent) implements CustomPacketPayload {
    public static final Type<Eruption> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "eruption"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Eruption> CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Eruption::x, ByteBufCodecs.DOUBLE, Eruption::y, ByteBufCodecs.DOUBLE, Eruption::z,
            ByteBufCodecs.VAR_LONG, Eruption::from, ByteBufCodecs.VAR_INT, Eruption::ticks,
            ByteBufCodecs.VAR_INT, Eruption::width, ByteBufCodecs.BOOL, Eruption::violent, Eruption::new);
    static final Eruption NONE = new Eruption(0, 0, 0, 0, 0, 0, false);
    private static final double GROWING = 20 * 5;
    private static final double FADING = 20 * 25;
    /** How thick the smoke of a volcano is that does not erupt. */
    private static final double SMOKE = 0.4;

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    void send(ServerLevel level) {
        level.players().forEach(this::send);
    }

    void send(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, TYPE)) {
            ServerPlayNetworking.send(player, this);
        }
    }

    /** 0 when there is nothing, 1 at full strength. */
    public double strength(double time) {
        double age = time - from;
        double t = Math.clamp(Math.min(age / GROWING, (ticks - age) / FADING), 0, 1);
        return t * t * (3 - 2 * t) * (violent ? 1 : SMOKE);
    }

    @Override
    public Type<Eruption> type() {
        return TYPE;
    }
}
