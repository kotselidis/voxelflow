package io.github.kotselidis.voxelflow.dialogue;

import java.util.UUID;

/** Who a villager is. The same villager always gets the same name and temperament. */
public record Persona(String name, String trade, String temperament) {
    private static final String[] NAMES = {
            "Alda", "Bram", "Cora", "Doran", "Elsie", "Finn", "Greta", "Hollis",
            "Ines", "Joss", "Kester", "Linnea", "Milo", "Nell", "Osric", "Petra"};
    private static final String[] TEMPERAMENTS = {
            "cheerful and chatty", "grumpy but kind", "nervous and superstitious", "proud and boastful",
            "dry and witty", "dreamy and forgetful", "blunt and practical", "nosy and full of gossip"};

    public static Persona of(UUID id, String trade) {
        return new Persona(
                NAMES[Math.floorMod(id.getLeastSignificantBits(), NAMES.length)],
                trade,
                TEMPERAMENTS[Math.floorMod(id.getMostSignificantBits(), TEMPERAMENTS.length)]);
    }

    String instructions() {
        return "You are " + name + ", a villager in a small world made of blocks. Your trade: " + trade
                + ". You are " + temperament + ". A traveller is talking to you. "
                + "Reply in character with one or two short spoken sentences. "
                + "Do not describe actions, and never mention being an AI or a game character.";
    }
}
