package local.radar;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Read-only, in-memory PNGs for the editor's image block; never binds the LAN. */
final class PreviewServer implements Closeable {
    private static final int LIMIT = 8;
    private final ServerSocket listener;
    private final Map<String, byte[]> images = new LinkedHashMap<>();
    private volatile Socket client;

    PreviewServer() throws IOException {
        listener = new ServerSocket();
        try { listener.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 4); }
        catch (IOException e) { listener.close(); throw e; }
        Thread worker = new Thread(this::serve, "RadarPreviewImages");
        worker.setDaemon(true);
        worker.start();
    }

    synchronized String store(byte[] png) {
        if (png.length > 1048576) throw new IllegalArgumentException("Preview exceeds 1 MB");
        String path = "/" + UUID.randomUUID() + ".png";
        images.put(path, png);
        if (images.size() > LIMIT) images.remove(images.keySet().iterator().next());
        return "http://127.0.0.1:" + listener.getLocalPort() + path;
    }

    synchronized void remove(String url) { images.remove(url.substring(url.lastIndexOf('/'))); }

    private void serve() {
        while (!listener.isClosed()) {
            try (Socket socket = listener.accept()) {
                client = socket;
                if (listener.isClosed()) return;
                socket.setSoTimeout(1000);
                respond(socket);
            } catch (IOException ignored) {
                // A cancelled, malformed or slow local request must not stop the listener.
            } finally { client = null; }
        }
    }

    private void respond(Socket socket) throws IOException {
        InputStream input = socket.getInputStream();
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        int state = 0;
        long deadline = System.nanoTime() + 1_000_000_000L;
        for (int i = 0; i < 4096 && state < 4; i++) {
            if (System.nanoTime() > deadline) return;
            int b = input.read();
            if (b < 0) return;
            header.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = b == '\r' ? 1 : 0;
        }
        if (state != 4) return;
        String request = new String(header.toByteArray(), StandardCharsets.US_ASCII);
        String[] line = request.substring(0, request.indexOf("\r\n")).split(" ");
        byte[] png;
        synchronized (this) {
            png = line.length == 3 && line[0].equals("GET") && line[2].startsWith("HTTP/1.")
                    ? images.get(line[1]) : null;
        }
        OutputStream out = socket.getOutputStream();
        String response = png == null ? "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n"
                : "HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: " + png.length + "\r\n";
        out.write((response + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        if (png != null) out.write(png);
    }

    @Override public void close() throws IOException {
        listener.close();
        Socket active = client;
        if (active != null) active.close();
        synchronized (this) { images.clear(); }
    }
}
