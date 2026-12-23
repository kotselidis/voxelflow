package io.github.kotselidis.voxelflow.mod;

import com.mojang.serialization.Codec;
import io.github.kotselidis.voxelflow.dialogue.Persona;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.HashSet;
import java.util.Set;

/** Villagers' names. Each is chosen when first needed and saved with the villager. */
public final class Names {
    /** Villagers this close to each other get different names. */
    private static final int NEIGHBOURHOOD = 128;
    private static final AttachmentType<String> NAME = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("voxelflow", "name"), Codec.STRING);

    private Names() {
    }

    /** Loads this class, since saved data must be registered before any world opens. */
    static void register() {
    }

    /** Runs on the server thread. */
    public static String of(Villager villager) {
        String name = villager.getAttached(NAME);
        if (name == null) {
            Set<String> taken = new HashSet<>();
            for (Villager v : villager.level().getEntitiesOfClass(Villager.class,
                    villager.getBoundingBox().inflate(NEIGHBOURHOOD))) {
                if (v.hasAttached(NAME)) {
                    taken.add(v.getAttached(NAME));
                }
            }
            name = Persona.name(villager.getUUID(), taken);
            villager.setAttached(NAME, name);
        }
        return name;
    }
}
