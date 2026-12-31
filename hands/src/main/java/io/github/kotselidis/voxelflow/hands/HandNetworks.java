package io.github.kotselidis.voxelflow.hands;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/** The files of the two networks. They are downloaded the first time that somebody uses their hands, 8 MB in all. */
public record HandNetworks(Path palms, Path points) {
    private static final String FROM = "https://media.githubusercontent.com/media/opencv/opencv_zoo/56cef36ae45e5a6da7eba01a91631f6d7e955da1/models/";
    private static final String PALMS = "palm_detection_mediapipe/palm_detection_mediapipe_2023feb.onnx";
    private static final String PALMS_SHA_256 = "78ff51c38496b7fc8b8ebdb6cc8c1abb02fa6c38427c6848254cdaba57fcce7c";
    private static final String POINTS = "handpose_estimation_mediapipe/handpose_estimation_mediapipe_2023feb.onnx";
    private static final String POINTS_SHA_256 = "db0898ae717b76b075d9bf563af315b29562e11f8df5027a1ef07b02bef6d81c";

    static Path folder() {
        return Path.of(System.getProperty("user.home"), ".cache", "voxelflow", "hands");
    }

    static boolean areHere() {
        return Files.exists(folder().resolve("palms.onnx")) && Files.exists(folder().resolve("points.onnx"));
    }

    static HandNetworks get() throws IOException, InterruptedException {
        return new HandNetworks(get(PALMS, folder().resolve("palms.onnx"), PALMS_SHA_256),
                get(POINTS, folder().resolve("points.onnx"), POINTS_SHA_256));
    }

    private static Path get(String name, Path to, String sha256) throws IOException, InterruptedException {
        if (Files.exists(to)) {
            return to;
        }
        Files.createDirectories(to.getParent());
        Path part = Files.createTempFile(to.getParent(), "download", ".part");
        try (HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build()) {
            HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(URI.create(FROM + name)).build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200) {
                    throw new IOException("the download of the hand networks answered " + response.statusCode());
                }
                Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
            }
            String is = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(part)));
            if (!is.equals(sha256)) {
                throw new IOException("the download of the hand networks is damaged");
            }
            return Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            Files.deleteIfExists(part);
        }
    }
}
