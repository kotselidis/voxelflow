package io.github.kotselidis.voxelflow.installer;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DownloaderTest {
    private final byte[] content = new byte[500_000];
    @TempDir
    Path folder;
    private HttpServer server;
    private String requested;
    private boolean supportsRanges = true;
    private int cutShortAt = Integer.MAX_VALUE;

    @BeforeEach
    void serve() throws IOException {
        new Random(1).nextBytes(content);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/file", exchange -> {
            requested = exchange.getRequestHeaders().getFirst("Range");
            int from = requested == null || !supportsRanges ? 0 : Integer.parseInt(requested.replaceAll("\\D", ""));
            byte[] body = Arrays.copyOfRange(content, from, Math.min(content.length, cutShortAt));
            exchange.sendResponseHeaders(from > 0 ? 206 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private Contents.Download file() throws Exception {
        String sum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        return new Contents.Download("file", content.length, sum, "http://localhost:" + server.getAddress().getPort() + "/file");
    }

    @Test
    void continuesWhereItStopped() throws Exception {
        Path target = folder.resolve("file");
        assertThrows(CancellationException.class, () -> new Downloader().fetch(file(), target, done -> {
            if (done > 200_000) {
                throw new CancellationException();
            }
        }));
        assertFalse(Files.exists(target));
        long had = Files.size(folder.resolve("file.part"));
        assertTrue(had > 200_000);
        new Downloader().fetch(file(), target, done -> { });
        assertEquals("bytes=" + had + "-", requested);
        assertArrayEquals(content, Files.readAllBytes(target));
        assertFalse(Files.exists(folder.resolve("file.part")));
    }

    @Test
    void startsAgainWhenTheServerCannotContinue() throws Exception {
        supportsRanges = false;
        Files.write(folder.resolve("file.part"), new byte[1000]);
        new Downloader().fetch(file(), folder.resolve("file"), done -> { });
        assertArrayEquals(content, Files.readAllBytes(folder.resolve("file")));
    }

    @Test
    void refusesDamagedFiles() throws Exception {
        Contents.Download expected = file();
        content[1000]++;
        assertThrows(IOException.class, () -> new Downloader().fetch(expected, folder.resolve("file"), done -> { }));
        assertFalse(Files.exists(folder.resolve("file")));
        assertFalse(Files.exists(folder.resolve("file.part")));
    }

    @Test
    void keepsWhatArrivedBeforeTheConnectionBroke() throws Exception {
        cutShortAt = 300_000;
        assertThrows(IOException.class, () -> new Downloader().fetch(file(), folder.resolve("file"), done -> { }));
        assertEquals(300_000, Files.size(folder.resolve("file.part")));
    }

    @Test
    void replacesAFileOfTheRightSizeWithTheWrongContent() throws Exception {
        Files.write(folder.resolve("file"), new byte[content.length]);
        new Downloader().fetch(file(), folder.resolve("file"), done -> { });
        assertArrayEquals(content, Files.readAllBytes(folder.resolve("file")));
    }
}
