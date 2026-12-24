package io.github.kotselidis.voxelflow.installer;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** What this installer was built to install. */
record Contents(String version, String minecraft, String loader, List<Download> gpu, List<Download> mods) {
    record Download(String name, long size, String sha256, String url) {
    }

    static Contents read() throws IOException {
        try (Reader in = new InputStreamReader(open("contents.json"), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(in, Contents.class);
        }
    }

    /** The mod itself travels inside the installer. */
    static InputStream mod() throws IOException {
        return open("voxelflow.jar");
    }

    static byte[] icon() throws IOException {
        try (InputStream in = open("icon.png")) {
            return in.readAllBytes();
        }
    }

    private static InputStream open(String name) throws IOException {
        InputStream in = Contents.class.getResourceAsStream("/" + name);
        if (in == null) {
            throw new IOException("This installer is incomplete: " + name + " is missing");
        }
        return in;
    }
}
