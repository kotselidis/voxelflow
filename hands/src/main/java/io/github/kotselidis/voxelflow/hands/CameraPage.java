package io.github.kotselidis.voxelflow.hands;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A page that hands over the pictures of the camera, as a browser may ask for the camera and Java cannot. Only this
 * computer can reach it, and it only takes pictures from a page that was opened with the right key.
 */
final class CameraPage implements AutoCloseable {
    /** Both are called on the threads of the page. */
    interface Eyes {
        News news();

        /** @return what to show below the picture */
        String look(byte[] rgb, int width, int height) throws InterruptedException;
    }

    record News(boolean ready, boolean broken, String text) {
    }

    /** Browsers remember for each port whether the page may use the camera, so it should stay the same. */
    private static final int PORT = 8151;
    private static final int MORE_PORTS = 8;
    private static final int LARGEST = 1280;
    private static final String KEY_HEADER = "X-VoxelFlow-Key";

    private final HttpServer server;
    private final ExecutorService executor = Executors.newFixedThreadPool(2, Thread.ofPlatform().name("voxelflow-camera-", 0).daemon().factory());
    private final Eyes eyes;
    private final String key;

    CameraPage(Eyes eyes) throws IOException {
        this.eyes = eyes;
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        key = HexFormat.of().formatHex(random);
        // Without this, every answer may wait for 40 ms.
        System.setProperty("sun.net.httpserver.nodelay", "true");
        server = open();
        server.setExecutor(executor);
        server.createContext("/", this::answer);
        server.start();
    }

    private static HttpServer open() throws IOException {
        for (int port = PORT; ; port++) {
            try {
                return HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
            } catch (BindException e) {
                if (port == PORT + MORE_PORTS) {
                    throw e;
                }
            }
        }
    }

    /** What follows the # stays in the browser. */
    URI address() {
        return URI.create("http://localhost:" + server.getAddress().getPort() + "/#" + key);
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            boolean isPost = exchange.getRequestMethod().equals("POST");
            // Another site may have a name that leads here.
            String host = exchange.getRequestHeaders().getFirst("Host");
            if (host == null || !host.equals("localhost:" + server.getAddress().getPort())) {
                send(exchange, 403, "text/plain", "");
            } else if (path.equals("/") && !isPost) {
                try (InputStream page = CameraPage.class.getResourceAsStream("camera.html")) {
                    send(exchange, 200, "text/html; charset=utf-8", new String(page.readAllBytes(), StandardCharsets.UTF_8));
                }
            } else if (!isPost || !hasKey(exchange)) {
                send(exchange, 403, "text/plain", "");
            } else if (path.equals("/news")) {
                News news = eyes.news();
                send(exchange, 200, "text/plain; charset=utf-8", (news.broken() ? "broken" : news.ready() ? "ready" : "wait") + "\n" + news.text());
            } else if (path.equals("/look")) {
                look(exchange);
            } else {
                send(exchange, 404, "text/plain", "");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            System.getLogger("voxelflow").log(System.Logger.Level.ERROR, "Could not look at a picture", e);
            throw e;
        }
    }

    /** Pages of other sites cannot send this header, as nobody here allows them to. */
    private boolean hasKey(HttpExchange exchange) {
        String given = exchange.getRequestHeaders().getFirst(KEY_HEADER);
        return given != null && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8));
    }

    /** A picture: its width and height with two bytes each, then three bytes for each dot. */
    private void look(HttpExchange exchange) throws IOException, InterruptedException {
        byte[] body = exchange.getRequestBody().readNBytes(4 + 3 * LARGEST * LARGEST);
        int width = body.length < 4 ? 0 : (body[0] & 255) << 8 | body[1] & 255;
        int height = body.length < 4 ? 0 : (body[2] & 255) << 8 | body[3] & 255;
        if (width == 0 || height == 0 || width > LARGEST || height > LARGEST || body.length != 4 + 3 * width * height) {
            send(exchange, 400, "text/plain", "");
            return;
        }
        byte[] rgb = new byte[body.length - 4];
        System.arraycopy(body, 4, rgb, 0, rgb.length);
        send(exchange, 200, "text/plain; charset=utf-8", eyes.look(rgb, width, height));
    }

    private static void send(HttpExchange exchange, int status, String type, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
