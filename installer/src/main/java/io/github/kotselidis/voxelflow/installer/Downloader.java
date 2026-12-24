package io.github.kotselidis.voxelflow.installer;

import io.github.kotselidis.voxelflow.installer.Contents.Download;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.LongConsumer;

/** Fetches files, picking up where an earlier attempt stopped, and keeps only those with the right checksum. */
final class Downloader {
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20)).build();

    /** @param progress told how much of this file is there */
    void fetch(Download file, Path target, LongConsumer progress) throws IOException, InterruptedException {
        if (isComplete(file, target)) {
            progress.accept(file.size());
            return;
        }
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        long have = Files.exists(part) ? Files.size(part) : 0;
        if (have > file.size()) {
            Files.delete(part);
            have = 0;
        }
        if (have < file.size()) {
            receive(file, part, have, progress);
        }
        if (!isComplete(file, part)) {
            Files.delete(part);
            throw new IOException(file.name() + " arrived damaged. Please try again.");
        }
        Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
    }

    String text(String url) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).build(),
                HttpResponse.BodyHandlers.ofString());
        check(response, url);
        return response.body();
    }

    private void receive(Download file, Path part, long have, LongConsumer progress) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(file.url())).timeout(Duration.ofSeconds(60));
        if (have > 0) {
            request.header("Range", "bytes=" + have + "-");
        }
        HttpResponse<InputStream> response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            check(response, file.url());
            boolean resumed = response.statusCode() == 206;
            long done = resumed ? have : 0;
            try (OutputStream out = Files.newOutputStream(part, StandardOpenOption.CREATE,
                    resumed ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[1 << 16];
                int count;
                while ((count = in.read(buffer)) > 0) {
                    out.write(buffer, 0, count);
                    done += count;
                    if (done > file.size()) {
                        break;
                    }
                    progress.accept(done);
                }
            }
            if (done < file.size()) {
                throw new IOException("The connection was lost while downloading " + file.name() + ". Try again to continue.");
            }
        }
    }

    private static void check(HttpResponse<?> response, String url) throws IOException {
        if (response.statusCode() / 100 != 2) {
            throw new IOException(URI.create(url).getHost() + " answered " + response.statusCode() + " for " + url);
        }
    }

    static boolean isComplete(Download file, Path path) throws IOException {
        if (!Files.isRegularFile(path) || Files.size(path) != file.size()) {
            return false;
        }
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 20];
            int count;
            while ((count = in.read(buffer)) > 0) {
                digest.update(buffer, 0, count);
            }
            return HexFormat.of().formatHex(digest.digest()).equals(file.sha256());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
