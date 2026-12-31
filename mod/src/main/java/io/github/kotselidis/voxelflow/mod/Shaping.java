package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

import java.util.function.IntBinaryOperator;

/** What a player's game asks for once hands have given a volcano its shape, and what both sides know about where one may stand. */
public final class Shaping {
    public static final int LEAST_RADIUS = 12;
    public static final int MOST_RADIUS = 45;
    public static final int LEAST_HEIGHT = 10;
    public static final int MOST_HEIGHT = 48;
    /** Horizontally, from the player. */
    public static final int FARTHEST = 190;
    /** Between the player and its foot. */
    public static final int GAP = 2;
    private static final double NARROWEST = 0.55;
    private static final double WIDEST = 2.2;

    private Shaping() {
    }

    /** Let one rise there. The same seed and direction give the same shape as the one that the player saw. */
    public record Raise(int x, int z, int radius, int height, float towards, long seed) implements CustomPacketPayload {
        public static final Type<Raise> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "raise"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Raise> CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, Raise::x, ByteBufCodecs.INT, Raise::z, ByteBufCodecs.VAR_INT, Raise::radius,
                ByteBufCodecs.VAR_INT, Raise::height, ByteBufCodecs.FLOAT, Raise::towards, ByteBufCodecs.LONG, Raise::seed, Raise::new);

        @Override
        public Type<Raise> type() {
            return TYPE;
        }
    }

    /** Let the one that is there erupt. */
    public record Erupt() implements CustomPacketPayload {
        public static final Type<Erupt> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "erupt"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Erupt> CODEC = StreamCodec.unit(new Erupt());

        @Override
        public Type<Erupt> type() {
            return TYPE;
        }
    }

    /**
     * The land in one column.
     *
     * @param y       of the ground, or of what stands in the way
     * @param problem why nothing can rise there, or null
     */
    public record Ground(int y, String problem) {
    }

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Raise.TYPE, Raise.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Erupt.TYPE, Erupt.CODEC);
    }

    public static Ground ground(Level level, int x, int z) {
        return Site.ground(level, x, z);
    }

    /** The nearest height that is allowed. */
    public static int height(double wanted) {
        return (int) Math.clamp(Math.round(wanted), LEAST_HEIGHT, MOST_HEIGHT);
    }

    /** The nearest radius that is allowed for that height. */
    public static int radius(double wanted, int height) {
        return (int) Math.clamp(Math.round(wanted), Math.max(LEAST_RADIUS, Math.round(height * NARROWEST)), Math.min(MOST_RADIUS, Math.round(height * WIDEST)));
    }

    public static int crater(int radius) {
        return Math.clamp(Math.round(radius * 0.2f), 3, 9);
    }

    /** How far from its middle the land has to be free. The ridges reach a little further than the radius. */
    public static int half(int radius) {
        return (int) Math.ceil(radius * 1.12) + 1;
    }

    /** The direction in which the land is lowest. @param ground the height at x and z */
    public static double downhill(int x, int z, int half, IntBinaryOperator ground) {
        double best = 0;
        double lowest = Double.MAX_VALUE;
        for (int i = 0; i < 24; i++) {
            double angle = i * 2 * Math.PI / 24;
            double sum = 0;
            for (int step = 1; step <= 4; step++) {
                double r = half * (0.7 + 0.35 * step);
                sum += ground.applyAsInt((int) (x + r * Math.cos(angle)), (int) (z + r * Math.sin(angle)));
            }
            if (sum < lowest) {
                lowest = sum;
                best = angle;
            }
        }
        return best;
    }
}
