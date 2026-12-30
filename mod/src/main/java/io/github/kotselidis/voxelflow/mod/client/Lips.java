package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.voice.LipMotion;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/** Who is speaking right now, and how their lips move. All methods run on the render thread. */
final class Lips {
    /** How long a line keeps its speaker busy after the last sound, in seconds. */
    private static final double AFTERWARDS = 0.4;

    private record Line(LipMotion motion, long start) {
        double seconds() {
            return (System.nanoTime() - start) / 1e9;
        }

        boolean isOver() {
            return seconds() > motion.seconds() + AFTERWARDS;
        }
    }

    private static final Map<Integer, Line> LINES = new HashMap<>();

    private Lips() {
    }

    static void speak(Entity speaker, LipMotion motion) {
        LINES.values().removeIf(Line::isOver);
        LINES.put(speaker.getId(), new Line(motion, System.nanoTime()));
    }

    static boolean isSpeaking(Entity entity) {
        Line line = LINES.get(entity.getId());
        return line != null && !line.isOver();
    }

    static float open(Entity entity) {
        Line line = LINES.get(entity.getId());
        return line == null ? 0 : line.motion.open(line.seconds());
    }

    static float wide(Entity entity) {
        Line line = LINES.get(entity.getId());
        return line == null ? 0 : line.motion.wide(line.seconds());
    }

    /** The eyes of whoever speaks closest to {@code listener}, or null. */
    static Vec3 closest(Entity listener, double reach) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 best = null;
        double least = reach * reach;
        for (Map.Entry<Integer, Line> e : LINES.entrySet()) {
            if (e.getKey() == listener.getId() || e.getValue().isOver() || mc.level == null) {
                continue;
            }
            Entity speaker = mc.level.getEntity(e.getKey());
            if (speaker != null && speaker.distanceToSqr(listener) < least) {
                least = speaker.distanceToSqr(listener);
                best = speaker.getEyePosition();
            }
        }
        return best;
    }
}
