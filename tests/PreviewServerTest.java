package local.radar;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class PreviewServerTest {
    public static void main(String[] args) throws Exception {
        byte[] png = "fixture".getBytes(StandardCharsets.UTF_8);
        String url;
        try (PreviewServer server = new PreviewServer()) {
            url = server.store(png);
            if (!new URL(url).getHost().equals("127.0.0.1")) throw new AssertionError("not loopback");
            if (!Arrays.equals(new URL(url).openStream().readAllBytes(), png)) throw new AssertionError("wrong image");
            HttpURLConnection missing = (HttpURLConnection) new URL(url + "-invalid").openConnection();
            if (missing.getResponseCode() != 404) throw new AssertionError("unknown image exposed");
            missing.disconnect();
            for (int i = 0; i < 8; i++) server.store(png);
            HttpURLConnection expired = (HttpURLConnection) new URL(url).openConnection();
            if (expired.getResponseCode() != 404) throw new AssertionError("cache unbounded");
            expired.disconnect();
        }
        // The port is released once the accepting thread wakes, which can be just after close() returns.
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (accepts(new URL(url).getPort())) {
            if (System.nanoTime() > deadline) throw new AssertionError("listener not closed");
            Thread.sleep(10);
        }
        System.out.println("Preview image loopback, cache limit and shutdown tests passed");
    }

    private static boolean accepts(int port) throws java.io.IOException {
        try (java.net.Socket socket = new java.net.Socket("127.0.0.1", port)) { return true; }
        catch (java.net.ConnectException e) { return false; }
    }
}
