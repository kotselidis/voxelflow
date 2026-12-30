package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.Terrain;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Shows players the flow field that the latest crowd follows. */
public final class FlowView {
    /** How much of a field is shown around its goal. */
    private static final int SIZE = 160;
    private static final int FIGURES_TICKS = 10;

    /**
     * The part of a flow field around its goal. Of every column it holds the distance to the goal in tenths of a
     * block, or -1 where nobody can walk, the height of the floor, and the way: the direction as in {@link FlowField}, plus 16
     * times the cost of going there, which is high where there is danger.
     * A field without columns takes the picture away.
     */
    public record Picture(int goalX, int goalZ, int originX, int originZ, int width, int depth,
                          short[] distance, short[] floor, byte[] way) implements CustomPacketPayload {
        public static final Type<Picture> TYPE = new Type<>(Identifier.fromNamespaceAndPath("voxelflow", "flow"));
        static final Picture NONE = new Picture(0, 0, 0, 0, 0, 0, new short[0], new short[0], new byte[0]);
        private static final StreamCodec<RegistryFriendlyByteBuf, Picture> CODEC = StreamCodec.of(
                (buffer, picture) -> picture.write(buffer), Picture::read);

        private void write(FriendlyByteBuf out) {
            for (int i : new int[]{goalX, goalZ, originX, originZ, width, depth}) {
                out.writeInt(i);
            }
            for (int i = 0; i < distance.length; i++) {
                out.writeShort(distance[i]);
                out.writeShort(floor[i]);
                out.writeByte(way[i]);
            }
        }

        private static Picture read(FriendlyByteBuf in) {
            int goalX = in.readInt();
            int goalZ = in.readInt();
            int originX = in.readInt();
            int originZ = in.readInt();
            int width = in.readInt();
            int depth = in.readInt();
            if (width < 0 || depth < 0 || width > SIZE || depth > SIZE) {
                throw new IllegalArgumentException("A picture of " + width + " by " + depth);
            }
            Picture p = new Picture(goalX, goalZ, originX, originZ, width, depth,
                    new short[width * depth], new short[width * depth], new byte[width * depth]);
            for (int i = 0; i < width * depth; i++) {
                p.distance[i] = in.readShort();
                p.floor[i] = in.readShort();
                p.way[i] = in.readByte();
            }
            return p;
        }

        @Override
        public Type<Picture> type() {
            return TYPE;
        }

        public int stepX(int i) {
            return (way[i] & 15) % 3 - 1;
        }

        public int stepZ(int i) {
            return (way[i] & 15) / 3 - 1;
        }

        /** From 0, safe, to 1. */
        public float danger(int i) {
            return Math.max(0, (way[i] >> 4 & 15) - 1) / (float) (Terrain.MAX_COST - 1);
        }
    }

    private final CrowdManager crowds;
    /** The players who are watching, each with the field it saw last. */
    private final Map<UUID, FlowField> viewers = new HashMap<>();

    FlowView(CrowdManager crowds) {
        this.crowds = crowds;
    }

    static void register() {
        Figures.register();
        PayloadTypeRegistry.clientboundPlay().registerLarge(Picture.TYPE, Picture.CODEC, 1 << 20);
    }

    /** Returns false when the player's game cannot show it. */
    boolean show(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, Picture.TYPE)) {
            return false;
        }
        viewers.put(player.getUUID(), null);
        return true;
    }

    boolean isWatching(ServerPlayer player) {
        return viewers.containsKey(player.getUUID());
    }

    void hide(ServerPlayer player) {
        if (viewers.containsKey(player.getUUID())) {
            viewers.remove(player.getUUID());
            if (ServerPlayNetworking.canSend(player, Picture.TYPE)) {
                ServerPlayNetworking.send(player, Picture.NONE);
                ServerPlayNetworking.send(player, Figures.NONE);
            }
        }
    }

    void tick(ServerLevel level) {
        if (viewers.isEmpty()) {
            return;
        }
        if (level.getGameTime() % FIGURES_TICKS == 0) {
            sendFigures(level);
        }
        Crowd crowd = crowds.latest(level);
        Crowd.Map2D map = crowd == null ? null : crowd.map();
        if (crowd != null && map == null) {
            // Still being solved.
            return;
        }
        FlowField field = map == null ? null : map.field();
        Picture picture = null;
        for (ServerPlayer player : level.players()) {
            if (viewers.containsKey(player.getUUID()) && viewers.get(player.getUUID()) != field) {
                viewers.put(player.getUUID(), field);
                if (picture == null) {
                    picture = map == null ? Picture.NONE : draw(level, crowd, map);
                }
                // Whoever comes back may have left the mod behind.
                if (ServerPlayNetworking.canSend(player, Picture.TYPE)) {
                    ServerPlayNetworking.send(player, picture);
                }
            }
        }
    }

    private void sendFigures(ServerLevel level) {
        Solvers.Times times = crowds.solvers().times();
        Foresight foresight = VoxelFlowMod.escape().foresight(level);
        boolean judged = foresight != null && !Double.isNaN(foresight.learnedMiss());
        Figures figures = crowds.latest(level) == null || times.solved() == 0 ? Figures.NONE
                : new Figures(times.width(), times.depth(), times.onGpu(), (float) times.gpu(), (float) times.cpu(),
                crowds.solvers().perSecond(), crowds.walking(level),
                judged ? (float) foresight.learnedMiss() : 0, judged ? (float) foresight.simpleMiss() : 0);
        for (ServerPlayer player : level.players()) {
            if (viewers.containsKey(player.getUUID()) && ServerPlayNetworking.canSend(player, Figures.TYPE)) {
                ServerPlayNetworking.send(player, figures);
            }
        }
    }

    private static Picture draw(ServerLevel level, Crowd crowd, Crowd.Map2D map) {
        FlowField field = map.field();
        Terrain terrain = map.terrain();
        BlockPos goal = crowd.goal();
        int fromX = Math.clamp(goal.getX() - crowd.originX() - SIZE / 2, 0, Math.max(0, field.width() - SIZE));
        int fromZ = Math.clamp(goal.getZ() - crowd.originZ() - SIZE / 2, 0, Math.max(0, field.depth() - SIZE));
        int width = Math.min(SIZE, field.width());
        int depth = Math.min(SIZE, field.depth());
        Picture p = new Picture(goal.getX(), goal.getZ(), crowd.originX() + fromX, crowd.originZ() + fromZ, width, depth,
                new short[width * depth], new short[width * depth], new byte[width * depth]);
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                int i = z * width + x;
                int from = (fromZ + z) * field.width() + fromX + x;
                boolean reachable = field.isReachable(fromX + x, fromZ + z);
                p.distance[i] = reachable ? (short) Math.min(Short.MAX_VALUE, field.distance()[from]) : -1;
                p.floor[i] = (short) (level.getMinY() + terrain.height(fromX + x, fromZ + z));
                p.way[i] = (byte) (field.direction()[from] | terrain.cost(fromX + x, fromZ + z) << 4);
            }
        }
        return p;
    }
}
