package io.github.kotselidis.voxelflow.hands;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CameraPageTest {
    private static final CameraPage.Eyes EYES = new CameraPage.Eyes() {
        @Override
        public CameraPage.News news() {
            return new CameraPage.News(true, false, "Look");
        }

        @Override
        public String look(byte[] rgb, int width, int height) {
            return width + " by " + height + ", last " + rgb[rgb.length - 1];
        }
    };

    private static HttpResponse<String> post(HttpClient http, URI page, String path, String key, byte[] body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(page.resolve(path)).POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (key != null) {
            request.header("X-VoxelFlow-Key", key);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void onlyThePageItselfCanSendPictures() throws Exception {
        byte[] picture = new byte[4 + 3 * 2 * 3];
        picture[1] = 2;
        picture[3] = 3;
        picture[picture.length - 1] = 7;
        try (CameraPage page = new CameraPage(EYES); HttpClient http = HttpClient.newHttpClient()) {
            URI address = page.address();
            String key = address.getFragment();
            HttpResponse<String> html = http.send(HttpRequest.newBuilder(address).build(), HttpResponse.BodyHandlers.ofString());
            assertTrue(html.body().contains("getUserMedia"));
            assertEquals(403, post(http, address, "/look", null, picture).statusCode());
            assertEquals(403, post(http, address, "/look", "0".repeat(32), picture).statusCode());
            assertEquals(403, http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + address.getPort() + "/")).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode(), "another name for this computer");
            assertEquals("2 by 3, last 7", post(http, address, "/look", key, picture).body());
            assertEquals("ready\nLook", post(http, address, "/news", key, new byte[0]).body());
            assertEquals(400, post(http, address, "/look", key, new byte[]{0, 2, 0, 3, 1}).statusCode());
        }
    }
}
