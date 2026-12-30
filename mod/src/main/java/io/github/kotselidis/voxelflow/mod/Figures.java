package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * What it takes to steer the crowds, for players who watch the flow field. Times are in milliseconds, 0 while unknown.
 * The misses say how many blocks a whirlwind's forecasts are usually off, by the network and by a simple guess, or 0.
 * Without a width there is nothing to show.
 */
public record Figures(int width, int depth, boolean onGpu, float gpu, float cpu, int perSecond, int walking,
                      float learnedMiss, float simpleMiss)
        implements CustomPacketPayload {
    public static final Type<Figures> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "figures"));
    static final Figures NONE = new Figures(0, 0, false, 0, 0, 0, 0, 0, 0);
    private static final StreamCodec<RegistryFriendlyByteBuf, Figures> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Figures::width, ByteBufCodecs.VAR_INT, Figures::depth, ByteBufCodecs.BOOL, Figures::onGpu,
            ByteBufCodecs.FLOAT, Figures::gpu, ByteBufCodecs.FLOAT, Figures::cpu,
            ByteBufCodecs.VAR_INT, Figures::perSecond, ByteBufCodecs.VAR_INT, Figures::walking,
            ByteBufCodecs.FLOAT, Figures::learnedMiss, ByteBufCodecs.FLOAT, Figures::simpleMiss, Figures::new);

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
    }

    @Override
    public Type<Figures> type() {
        return TYPE;
    }
}
