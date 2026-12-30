package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.HashMap;
import java.util.Map;

/** How a villager feels. Players with the mod see it in its face. The weakest feelings come first. */
public enum Mood {
    CALM, HAPPY, RELIEVED, SAD, DOUBTFUL, SURPRISED, AFRAID;

    private static final int CHECK_TICKS = 5;
    private static final int RELIEF_TICKS = 100;
    private static final Mood[] ALL = values();
    private static final AttachmentType<Mood> TYPE = AttachmentRegistry.<Mood>create(Identifier.fromNamespaceAndPath("voxelflow", "mood"),
            builder -> builder.syncWith(ByteBufCodecs.BYTE.map(b -> ALL[Math.floorMod(b, ALL.length)], m -> (byte) m.ordinal()).cast(),
                    AttachmentSyncPredicate.all()));
    /** When it passes. Only touched by the server thread. */
    private static final Map<Villager, Long> ENDS = new HashMap<>();

    static void register() {
        // Loading this class is enough, but it has to happen before any world opens.
    }

    public static Mood of(Villager villager) {
        return villager.getAttachedOrElse(TYPE, CALM);
    }

    /** Lasts for {@code ticks}, unless there is a stronger feeling. */
    public static void feel(Villager villager, Mood mood, int ticks) {
        Mood now = of(villager);
        if (mood.ordinal() < now.ordinal()) {
            return;
        }
        ENDS.put(villager, villager.level().getGameTime() + ticks);
        if (mood != now) {
            villager.setAttached(TYPE, mood);
        }
    }

    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % CHECK_TICKS != 0) {
            return;
        }
        ENDS.entrySet().removeIf(e -> {
            Villager villager = e.getKey();
            if (villager.isRemoved()) {
                return true;
            }
            if (villager.level() != level || now < e.getValue()) {
                return false;
            }
            if (of(villager) == AFRAID) {
                villager.setAttached(TYPE, RELIEVED);
                e.setValue(now + RELIEF_TICKS);
                return false;
            }
            villager.removeAttached(TYPE);
            return true;
        });
    }

    static void clear() {
        ENDS.clear();
    }
}
