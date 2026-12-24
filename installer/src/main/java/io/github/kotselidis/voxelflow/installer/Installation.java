package io.github.kotselidis.voxelflow.installer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.kotselidis.voxelflow.installer.Contents.Download;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Adds VoxelFlow to the Minecraft launcher as a profile of its own, with a game folder of its own, so that it shares
 * neither mods nor worlds with the player's other profiles.
 */
final class Installation {
    static final String PROFILE = "voxelflow";
    /** The launcher from the Microsoft Store keeps a list of its own. */
    private static final List<String> PROFILE_LISTS = List.of("launcher_profiles.json", "launcher_profiles_microsoft_store.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final long SPARE_BYTES = 500_000_000;

    private final Path minecraft;
    private final Path game;
    private final Contents contents;
    private final Downloader downloader = new Downloader();

    Installation(Path minecraft, Contents contents) {
        this.minecraft = minecraft.toAbsolutePath().normalize();
        this.contents = contents;
        game = this.minecraft.resolve("voxelflow");
    }

    static Path defaultFolder() {
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name");
        if (os.startsWith("Mac")) {
            return Path.of(home, "Library", "Application Support", "minecraft");
        }
        String appData = System.getenv("APPDATA");
        return os.startsWith("Windows") && appData != null ? Path.of(appData, ".minecraft") : Path.of(home, ".minecraft");
    }

    /** Why VoxelFlow cannot run here, or null if it can. */
    static String unsupported() {
        return System.getProperty("os.name").startsWith("Mac") && System.getProperty("os.arch").equals("aarch64") ? null
                : "This version of VoxelFlow only runs on Macs with Apple silicon.";
    }

    static boolean isLauncherRunning() {
        return ProcessHandle.allProcesses().anyMatch(p -> p.info().command().filter(c -> c.contains("/Minecraft.app/")).isPresent());
    }

    boolean isInstalled() {
        return Files.exists(game.resolve("gpu"));
    }

    boolean has(Model model) {
        return model.files.stream().allMatch(f -> Files.exists(folder(model).resolve(f.name())));
    }

    void install(Set<Model> models, Progress progress) throws IOException, InterruptedException {
        List<Path> lists = profileLists();
        for (Path list : lists) {
            // Better to find out now than after a long download.
            read(list);
        }
        List<Step> steps = new ArrayList<>();
        contents.gpu().forEach(f -> steps.add(new Step("Downloading TornadoVM", f, game.resolve("gpu").resolve(f.name()))));
        contents.mods().forEach(f -> steps.add(new Step("Downloading Fabric API", f, game.resolve("mods").resolve(f.name()))));
        models.stream().sorted().forEach(m -> m.files.forEach(
                f -> steps.add(new Step("Downloading: " + m.title, f, folder(m).resolve(f.name())))));
        long total = steps.stream().mapToLong(s -> s.file.size()).sum();
        checkSpace(steps);

        progress.step("Preparing");
        JsonObject version = version(JsonParser.parseString(downloader.text("https://meta.fabricmc.net/v2/versions/loader/"
                + contents.minecraft() + "/" + contents.loader() + "/profile/json")).getAsJsonObject());
        long before = 0;
        for (Step s : steps) {
            progress.step(s.title);
            long start = before;
            downloader.fetch(s.file, s.target, done -> progress.bytes(start + done, total));
            before += s.file.size();
        }

        progress.step("Setting up the game");
        keepOnly(game.resolve("gpu"), contents.gpu());
        removeOldMods();
        try (InputStream mod = Contents.mod()) {
            Files.copy(mod, game.resolve("mods").resolve("voxelflow-" + contents.version() + ".jar"), StandardCopyOption.REPLACE_EXISTING);
        }
        settings(models);
        Path versionFolder = minecraft.resolve("versions").resolve(PROFILE);
        Files.createDirectories(versionFolder);
        write(versionFolder.resolve(PROFILE + ".json"), version);
        // The launcher expects a jar beside the description, though this one has nothing to add to the game.
        Files.write(versionFolder.resolve(PROFILE + ".jar"), new byte[0]);
        // Last, so that the launcher never offers half an installation.
        for (Path list : lists) {
            addProfile(list);
        }
        progress.step("Done");
    }

    /** Takes everything away but the player's worlds, screenshots and settings. */
    void remove() throws IOException {
        for (Path list : profileLists()) {
            JsonObject json = read(list);
            if (json.has("profiles") && json.getAsJsonObject("profiles").remove(PROFILE) != null) {
                write(list, json);
            }
        }
        delete(minecraft.resolve("versions").resolve(PROFILE));
        delete(game.resolve("gpu"));
        delete(game.resolve("models"));
        removeOldMods();
        for (Download f : contents.mods()) {
            Files.deleteIfExists(game.resolve("mods").resolve(f.name()));
        }
    }

    private record Step(String title, Download file, Path target) {
    }

    private Path folder(Model model) {
        return game.resolve("models").resolve(model.folder);
    }

    private List<Path> profileLists() throws IOException {
        List<Path> lists = PROFILE_LISTS.stream().map(minecraft::resolve).filter(Files::exists).toList();
        if (lists.isEmpty()) {
            throw new IOException("There is no Minecraft launcher set up in " + minecraft
                    + ". Install the launcher, start it once, close it and try again.");
        }
        return lists;
    }

    private void checkSpace(List<Step> steps) throws IOException {
        long needed = SPARE_BYTES;
        for (Step s : steps) {
            if (!Files.exists(s.target)) {
                needed += s.file.size();
            }
        }
        long free = Files.getFileStore(minecraft).getUsableSpace();
        if (free < needed) {
            throw new IOException(String.format("There is not enough room: this needs %.1f GB, and %.1f GB are free.", needed / 1e9, free / 1e9));
        }
    }

    /** Fabric's own description of the game, plus what TornadoVM needs. */
    private JsonObject version(JsonObject fabric) {
        fabric.addProperty("id", PROFILE);
        JsonObject arguments = fabric.getAsJsonObject("arguments");
        JsonArray jvm = arguments.getAsJsonArray("jvm");
        String jars = contents.gpu().stream().map(f -> game.resolve("gpu").resolve(f.name()).toString())
                .collect(Collectors.joining(File.pathSeparator));
        for (String argument : List.of("--module-path", jars, "--add-modules", "ALL-MODULE-PATH,jdk.incubator.vector",
                "--enable-native-access=ALL-UNNAMED,tornado.runtime", "-Dtornado.device.memory=4GB", "-Dfabric.systemLibraries=" + jars)) {
            jvm.add(argument);
        }
        return fabric;
    }

    private void addProfile(Path list) throws IOException {
        JsonObject json = read(list);
        Path backup = list.resolveSibling(list.getFileName() + ".before-voxelflow");
        if (Files.notExists(backup)) {
            Files.copy(list, backup);
        }
        if (!json.has("profiles")) {
            json.add("profiles", new JsonObject());
        }
        JsonObject profiles = json.getAsJsonObject("profiles");
        String now = Instant.now().toString();
        // Keeps what the player may have changed, such as the memory for the game.
        JsonObject profile = profiles.has(PROFILE) ? profiles.getAsJsonObject(PROFILE) : new JsonObject();
        if (!profile.has("created")) {
            profile.addProperty("created", now);
            profile.addProperty("name", "VoxelFlow");
            profile.addProperty("icon", "data:image/png;base64," + Base64.getEncoder().encodeToString(Contents.icon()));
            profile.addProperty("type", "custom");
        }
        profile.addProperty("lastUsed", now);
        profile.addProperty("lastVersionId", PROFILE);
        profile.addProperty("gameDir", game.toString());
        profiles.add(PROFILE, profile);
        write(list, json);
    }

    private void settings(Set<Model> models) throws IOException {
        Path file = game.resolve("config").resolve("voxelflow.properties");
        Properties settings = new Properties();
        if (Files.exists(file)) {
            try (Reader in = Files.newBufferedReader(file)) {
                settings.load(in);
            }
        }
        for (Model m : Model.values()) {
            Path ours = m.files.size() == 1 ? folder(m).resolve(m.files.get(0).name()) : folder(m);
            String current = settings.getProperty(m.setting, "").strip();
            if (models.contains(m)) {
                settings.setProperty(m.setting, ours.toString());
            } else if (current.isEmpty() || current.equals(ours.toString())) {
                settings.setProperty(m.setting, "");
            }
        }
        Files.createDirectories(file.getParent());
        try (Writer out = Files.newBufferedWriter(file)) {
            settings.store(out, "Where VoxelFlow finds its models. Leave one empty to turn it off.");
        }
    }

    private void removeOldMods() throws IOException {
        Path mods = game.resolve("mods");
        if (Files.isDirectory(mods)) {
            try (Stream<Path> files = Files.list(mods)) {
                for (Path p : files.toList()) {
                    String name = p.getFileName().toString();
                    boolean older = name.startsWith("fabric-api-") && contents.mods().stream().noneMatch(f -> f.name().equals(name));
                    if (name.endsWith(".jar") && (name.startsWith("voxelflow-") || older)) {
                        Files.delete(p);
                    }
                }
            }
        }
    }

    /** Leftovers from another version would end up on the module path twice. */
    private static void keepOnly(Path folder, List<Download> wanted) throws IOException {
        Set<String> names = wanted.stream().map(Download::name).collect(Collectors.toSet());
        try (Stream<Path> files = Files.list(folder)) {
            for (Path p : files.filter(p -> !names.contains(p.getFileName().toString())).toList()) {
                delete(p);
            }
        }
    }

    private static void delete(Path path) throws IOException {
        if (Files.exists(path)) {
            try (Stream<Path> all = Files.walk(path)) {
                for (Path p : all.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(p);
                }
            }
        }
    }

    private static JsonObject read(Path file) throws IOException {
        try {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            throw new IOException("The launcher's file " + file + " cannot be read, so it was left alone.", e);
        }
    }

    /** All or nothing, as the launcher would lose every profile with half a file. */
    private static void write(Path file, JsonObject json) throws IOException {
        Path temporary = Files.createTempFile(file.getParent(), "voxelflow", ".json");
        try {
            Files.writeString(temporary, GSON.toJson(json));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
