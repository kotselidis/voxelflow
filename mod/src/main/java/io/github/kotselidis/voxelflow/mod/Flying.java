package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** What the game and the server tell each other while a player steers a whirlwind. */
public final class Flying {
    private Flying() {
    }

    /** Where the whirlwind is. The pilot's game says so, and the server passes it on to everybody else. */
    public record Place(double x, double z) implements CustomPacketPayload {
        public static final Type<Place> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "place"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Place> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Place::x, ByteBufCodecs.DOUBLE, Place::z, Place::new);

        @Override
        public Type<Place> type() {
            return TYPE;
        }
    }

    /** The player has had enough, of steering or of the show. */
    public record Leave() implements CustomPacketPayload {
        public static final Type<Leave> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "leave"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Leave> CODEC = StreamCodec.unit(new Leave());

        @Override
        public Type<Leave> type() {
            return TYPE;
        }
    }

    /**
     * How the pilot is doing.
     *
     * @param miss by how many blocks the villagers are usually wrong about where the whirlwind will be, 0 while unknown
     */
    public record Score(int caught, float miss) implements CustomPacketPayload {
        public static final Type<Score> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "score"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Score> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Score::caught, ByteBufCodecs.FLOAT, Score::miss, Score::new);

        @Override
        public Type<Score> type() {
            return TYPE;
        }
    }

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Place.TYPE, Place.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Leave.TYPE, Leave.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Place.TYPE, Place.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Score.TYPE, Score.CODEC);
    }
}
