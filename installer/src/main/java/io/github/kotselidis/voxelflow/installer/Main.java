package io.github.kotselidis.voxelflow.installer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

public final class Main {
    private static final String USAGE = """
            Without arguments, this opens a window. Otherwise:
              --install                 install or update, with all models
              --without NAME            leave out conversation, voices or microphone; can be repeated
              --remove                  remove VoxelFlow, but keep worlds and settings
              --minecraft FOLDER        where the launcher keeps its files""";

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            InstallerWindow.open(Contents.read());
            return;
        }
        Path minecraft = Installation.defaultFolder();
        Set<Model> models = EnumSet.allOf(Model.class);
        boolean install = false;
        boolean remove = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--install" -> install = true;
                case "--remove" -> remove = true;
                case "--minecraft" -> minecraft = Path.of(value(args, ++i));
                case "--without" -> models.remove(named(value(args, ++i)));
                default -> stop(USAGE);
            }
        }
        if (install == remove) {
            stop(USAGE);
        }
        String unsupported = Installation.unsupported();
        if (install && unsupported != null) {
            stop(unsupported);
        }
        if (minecraft.equals(Installation.defaultFolder()) && Installation.isLauncherRunning()) {
            stop("Please close the Minecraft launcher first.");
        }
        Installation installation = new Installation(minecraft, Contents.read());
        try {
            if (remove) {
                installation.remove();
                System.out.println("VoxelFlow was removed. Your worlds and settings are still in " + minecraft.resolve("voxelflow"));
            } else {
                installation.install(models, new ConsoleProgress());
                System.out.println("Open the Minecraft launcher and choose the VoxelFlow profile.");
            }
        } catch (IOException e) {
            stop(explain(e));
        }
    }

    static String explain(IOException e) {
        if (e instanceof java.net.ConnectException || e instanceof java.net.UnknownHostException || e instanceof java.net.http.HttpTimeoutException) {
            return "Could not reach the internet. Try again to continue where this stopped.";
        }
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    private static Model named(String name) {
        for (Model m : Model.values()) {
            if (m.title.equalsIgnoreCase(name)) {
                return m;
            }
        }
        stop(USAGE);
        return null;
    }

    private static String value(String[] args, int i) {
        if (i >= args.length) {
            stop(USAGE);
        }
        return args[i];
    }

    private static void stop(String message) {
        System.err.println(message);
        System.exit(1);
    }

    private static final class ConsoleProgress implements Progress {
        private String step = "";
        private int shown = -1;

        @Override
        public void step(String what) {
            if (!what.equals(step)) {
                step = what;
                System.out.println(what);
            }
        }

        @Override
        public void bytes(long done, long total) {
            int tenth = (int) (10 * done / total);
            if (tenth != shown) {
                shown = tenth;
                System.out.printf(Locale.ROOT, "  %d%% of %.0f MB%n", tenth * 10, total / 1e6);
            }
        }
    }
}
