package io.github.kotselidis.voxelflow.mod;

import com.mojang.serialization.Codec;
import io.github.kotselidis.voxelflow.dialogue.Persona;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Who has raised false alarms, as each villager remembers it. Saved with the villager. */
public final class Trust {
    private static final AttachmentType<Map<UUID, Integer>> FALSE_ALARMS = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("voxelflow", "false_alarms"),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.INT));

    private Trust() {
    }

    /** Loads this class, since saved data must be registered before any world opens. */
    static void register() {
    }

    /** How many false alarms by {@code speaker} this villager has fallen for since the last true one. */
    public static int falseAlarms(Villager villager, LivingEntity speaker) {
        Map<UUID, Integer> known = villager.getAttached(FALSE_ALARMS);
        return known == null ? 0 : known.getOrDefault(speaker.getUUID(), 0);
    }

    /** Most villagers are fooled once. A few forgive the first time, but nobody the second. */
    public static boolean believes(Villager villager, LivingEntity speaker) {
        int lies = falseAlarms(villager, speaker);
        return lies == 0 || lies == 1 && Persona.of(villager.getUUID(), "", "").isTrusting();
    }

    static void lose(Villager villager, LivingEntity speaker) {
        set(villager, speaker, falseAlarms(villager, speaker) + 1);
    }

    static void restore(Villager villager, LivingEntity speaker) {
        set(villager, speaker, 0);
    }

    private static void set(Villager villager, LivingEntity speaker, int count) {
        Map<UUID, Integer> known = villager.getAttached(FALSE_ALARMS);
        // Attached values must not be changed in place.
        Map<UUID, Integer> updated = known == null ? new HashMap<>() : new HashMap<>(known);
        if (count == 0) {
            updated.remove(speaker.getUUID());
        } else {
            updated.put(speaker.getUUID(), count);
        }
        villager.setAttached(FALSE_ALARMS, updated.isEmpty() ? null : Map.copyOf(updated));
    }
}
