package io.github.kotselidis.voxelflow.mod;

import com.mojang.math.Transformation;
import io.github.kotselidis.voxelflow.trust.Warning;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueOutput;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * A cloud and a skull above every villager, from red to green by how far it would believe one player about storms
 * and about monsters. All methods run on the server thread.
 */
final class TrustMarkers {
    private static final int REFRESH_TICKS = 10;
    private static final int BACKGROUND = 0x90101010;

    private static final class Marker extends Display.TextDisplay {
        private int shown = -1;

        Marker(Level level) {
            super(EntityTypes.TEXT_DISPLAY, level);
            setBillboardConstraints(BillboardConstraints.CENTER);
            setBackgroundColor(BACKGROUND);
            setTransformation(new Transformation(
                    new Vector3f(0, 0.12f, 0), new Quaternionf(), new Vector3f(1.1f), new Quaternionf()));
        }

        @Override
        public boolean shouldBeSaved() {
            return false;
        }

        @Override
        public boolean saveAsPassenger(ValueOutput output) {
            return false;
        }
    }

    private final Map<Villager, Marker> markers = new HashMap<>();
    private final Trust trust;
    private ServerPlayer about;

    TrustMarkers(Trust trust) {
        this.trust = trust;
    }

    void show(ServerPlayer player) {
        about = player;
    }

    void tick(ServerLevel level) {
        if (about == null || about.level() != level || level.getGameTime() % REFRESH_TICKS != 0) {
            return;
        }
        if (about.hasDisconnected()) {
            close();
            return;
        }
        markers.entrySet().removeIf(e -> {
            boolean gone = !e.getKey().isAlive() || e.getKey().isRemoved() || e.getValue().isRemoved()
                    || e.getKey().level() != level;
            if (gone) {
                e.getValue().discard();
            }
            return gone;
        });
        Warning storm = Trust.warning(about, Warning.Topic.STORM);
        Warning monsters = Trust.warning(about, Warning.Topic.MONSTER);
        for (Villager v : level.getEntitiesOfClass(Villager.class,
                about.getBoundingBox().inflate(Errands.VILLAGE_RADIUS), Villager::isAlive)) {
            Marker marker = markers.get(v);
            if (marker == null) {
                marker = new Marker(level);
                marker.snapTo(v.getX(), v.getY() + v.getBbHeight(), v.getZ());
                level.addFreshEntity(marker);
                marker.startRiding(v, true, false);
                markers.put(v, marker);
            }
            int left = colour(trust.belief(v, storm));
            int right = colour(trust.belief(v, monsters));
            // Sending the same text again would be a waste.
            if (marker.shown != left * 31 + right) {
                marker.shown = left * 31 + right;
                MutableComponent text = Component.literal("\u2601").withColor(left);
                marker.setText(text.append(Component.literal(" \u2620").withColor(right)));
            }
        }
    }

    /** Red, then yellow, then green, in 20 steps. */
    static int colour(double belief) {
        double b = Math.round(belief * 20) / 20.0;
        int red = (int) (255 * Math.min(1, 2 - 2 * b) * 0.85 + 38);
        int green = (int) (230 * Math.min(1, 2 * b) * 0.9 + 20);
        return red << 16 | green << 8 | 0x38;
    }

    void close() {
        markers.values().forEach(Marker::discard);
        markers.clear();
        about = null;
    }
}
