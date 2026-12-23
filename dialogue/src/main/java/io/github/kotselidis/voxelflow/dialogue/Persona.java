package io.github.kotselidis.voxelflow.dialogue;

import java.util.Set;
import java.util.UUID;

/** Who a villager is. */
public record Persona(String name, String trade, String temperament) {
    private static final String[] NAMES = {
            "Alda", "Bram", "Cora", "Doran", "Elsie", "Finn", "Greta", "Hollis",
            "Ines", "Joss", "Kester", "Linnea", "Milo", "Nell", "Osric", "Petra",
            "Quill", "Rosa", "Silas", "Tilda", "Ulric", "Vera", "Wendel", "Yara",
            "Alaric", "Bettina", "Cedric", "Dagny", "Edda", "Fabian", "Gilda", "Hugo",
            "Ingrid", "Jasper", "Katrin", "Leopold", "Mabel", "Nestor", "Odette", "Percy",
            "Ramona", "Stellan", "Thea", "Ursula", "Viggo", "Wilma", "Yorick", "Zelda",
            "Ansel", "Briony", "Casper", "Delia", "Emeric", "Flora", "Gunnar", "Hazel",
            "Ivo", "Juniper", "Konrad", "Lotte", "Magnus", "Nora", "Otto", "Philippa",
            "Roderick", "Sunniva", "Tobias", "Una", "Valentin", "Willa", "Xaver", "Yvette",
            "Zeno", "Agnes", "Basil", "Clover", "Dietrich", "Elowen", "Florian", "Gwen",
            "Hector", "Isolde", "Jorah", "Klara", "Lambert", "Maren", "Niklas", "Olive",
            "Pascal", "Rufus", "Saskia", "Theo", "Undine", "Vincent", "Winifred", "Zita"};
    private static final String[] TEMPERAMENTS = {
            "cheerful and chatty", "grumpy but kind", "nervous and superstitious", "proud and boastful",
            "dry and witty", "dreamy and forgetful", "blunt and practical", "nosy and full of gossip"};

    /** The same villager always gets the same temperament. */
    public static Persona of(UUID id, String name, String trade) {
        return new Persona(name, trade,
                TEMPERAMENTS[Math.floorMod(id.getMostSignificantBits(), TEMPERAMENTS.length)]);
    }

    /** Gives a liar a second chance, out of fear or because the first time is forgotten. */
    public boolean isTrusting() {
        return temperament.startsWith("nervous") || temperament.startsWith("dreamy");
    }

    /** A name for this villager that is not in {@code taken}, unless every name is. */
    public static String name(UUID id, Set<String> taken) {
        int first = Math.floorMod(id.getLeastSignificantBits(), NAMES.length);
        for (int i = 0; i < NAMES.length; i++) {
            String name = NAMES[(first + i) % NAMES.length];
            if (!taken.contains(name)) {
                return name;
            }
        }
        return NAMES[first];
    }

    String instructions() {
        return "You are " + name + ", a villager in a small world made of blocks. Your trade: " + trade
                + ". You are " + temperament + ". A traveller is talking to you. "
                + "Reply in character with one or two short spoken sentences. "
                + "Keep it suitable for children. Do not describe actions, and never mention being an AI or a game character.";
    }
}
