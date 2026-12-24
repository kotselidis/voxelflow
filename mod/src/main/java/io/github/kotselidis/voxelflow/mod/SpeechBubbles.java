package io.github.kotselidis.voxelflow.mod;

import com.mojang.math.Transformation;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueOutput;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/** Text above villagers' heads. Works with unmodified clients. All methods run on the server thread. */
final class SpeechBubbles {
    private static final int LINE_WIDTH = 160;
    private static final int BACKGROUND = 0xC0101010;
    private static final int THINKING_TICKS = 20 * 30;

    /** Rides its speaker and is never written to the world. */
    private static final class Bubble extends Display.TextDisplay {
        private long until;

        Bubble(Level level) {
            super(EntityTypes.TEXT_DISPLAY, level);
            setBillboardConstraints(BillboardConstraints.CENTER);
            setLineWidth(LINE_WIDTH);
            setBackgroundColor(BACKGROUND);
            setTransformation(new Transformation(
                    new Vector3f(0, 0.45f, 0), new Quaternionf(), new Vector3f(0.9f), new Quaternionf()));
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

    private final Map<LivingEntity, Bubble> bubbles = new HashMap<>();

    void think(LivingEntity speaker) {
        show(speaker, "...", THINKING_TICKS);
    }

    /** Text that is still being written. */
    void write(LivingEntity speaker, String text) {
        show(speaker, text, THINKING_TICKS);
    }

    /** A finished line, shown long enough to read. */
    void say(LivingEntity speaker, String text) {
        show(speaker, text, readingTicks(text));
        Speech.speak(speaker, text);
    }

    static int readingTicks(String text) {
        return 40 + text.length() * 3 / 2;
    }

    private void show(LivingEntity speaker, String text, int ticks) {
        if (!speaker.isAlive() || speaker.isRemoved() || !(speaker.level() instanceof ServerLevel level)) {
            return;
        }
        Bubble bubble = bubbles.get(speaker);
        if (bubble == null || bubble.isRemoved()) {
            bubble = new Bubble(level);
            bubble.snapTo(speaker.getX(), speaker.getY() + speaker.getBbHeight(), speaker.getZ());
            level.addFreshEntity(bubble);
            bubble.startRiding(speaker, true, false);
            bubbles.put(speaker, bubble);
        }
        bubble.setText(Component.literal(text));
        bubble.until = level.getGameTime() + ticks;
    }

    void hide(LivingEntity speaker) {
        Bubble bubble = bubbles.remove(speaker);
        if (bubble != null) {
            bubble.discard();
        }
    }

    void tick(ServerLevel level) {
        bubbles.entrySet().removeIf(e -> {
            Bubble bubble = e.getValue();
            if (bubble.level() != level) {
                return false;
            }
            if (e.getKey().isAlive() && !e.getKey().isRemoved() && !bubble.isRemoved()
                    && level.getGameTime() < bubble.until) {
                return false;
            }
            bubble.discard();
            return true;
        });
    }

    void close() {
        bubbles.values().forEach(Bubble::discard);
        bubbles.clear();
    }
}
