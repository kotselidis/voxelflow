package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** The player's choices in config/voxelflow.properties. A system property such as voxelflow.model overrides them. */
public final class Settings {
    private static final String DEFAULTS = """
            # A GGUF chat model for villager dialogue. Leave any of these empty to turn it off.
            model=
            # A folder with an Inflect speech model, for natural voices.
            voice=
            # A Parakeet speech recognition model, to speak to villagers.
            hearing=
            # Set to cinematic to start with sun rays, mist and cloud shadows. A key switches them at any time.
            look=
            # Set to tornadovm to have a Java kernel paint the TornadoVM, instead of a shader. Needs TornadoVM.
            graphics=
            # Set to plain to draw villagers as the game does, without faces that move.
            villagers=
            """;

    private Settings() {
    }

    /** Returns null for what is not set. */
    public static synchronized String get(String name) {
        String override = System.getProperty("voxelflow." + name);
        if (override != null) {
            return override.isBlank() ? null : override;
        }
        Path file = FabricLoader.getInstance().getConfigDir().resolve("voxelflow.properties");
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, DEFAULTS);
            }
            Properties properties = new Properties();
            try (Reader in = Files.newBufferedReader(file)) {
                properties.load(in);
            }
            String value = properties.getProperty(name, "").strip();
            return value.isEmpty() ? null : value;
        } catch (IOException e) {
            VoxelFlowMod.LOGGER.error("Could not read {}", file, e);
            return null;
        }
    }
}
