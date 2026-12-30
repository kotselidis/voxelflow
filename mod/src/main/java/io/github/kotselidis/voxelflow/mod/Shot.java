package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/**
 * One take of the show. The camera glides from one place to another, and turns from what it looks at first to what it
 * looks at last, or after the whirlwind while there is one. Without any ticks, the show is over.
 */
public record Shot(Vec3 from, Vec3 to, Vec3 at, Vec3 toAt, int ticks, boolean whirlwind, String caption) implements CustomPacketPayload {
    public static final Type<Shot> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "shot"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Shot> CODEC = StreamCodec.composite(
            Vec3.STREAM_CODEC, Shot::from, Vec3.STREAM_CODEC, Shot::to, Vec3.STREAM_CODEC, Shot::at, Vec3.STREAM_CODEC, Shot::toAt,
            ByteBufCodecs.VAR_INT, Shot::ticks, ByteBufCodecs.BOOL, Shot::whirlwind, ByteBufCodecs.stringUtf8(256), Shot::caption, Shot::new);
    static final Shot NONE = new Shot(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, 0, false, "");

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<Shot> type() {
        return TYPE;
    }
}
