package local.radar;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;
import me.jxl.kiosk.plugins.CardRenderer;
import me.jxl.kiosk.plugins.CardSurface;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.PluginHost;
import org.json.JSONArray;
import org.json.JSONObject;

public final class WeatherRadar implements KioskPlugin {
    private static final String TAG = "WeatherRadar";
    private static final String INDEX = "https://api.rainviewer.com/public/weather-maps.json";
    private static final String TILES = "https://tilecache.rainviewer.com";
    private static final String USER_AGENT = "WeatherRadar-KioskSatellite/1.0.0";
    private static final String MAP_TILES = "https://tile.openstreetmap.org/";
    private final CopyOnWriteArrayList<Renderer> renderers = new CopyOnWriteArrayList<>();
    private volatile List<Frame> timeline = Collections.emptyList();
    private ScheduledExecutorService network, animation;
    private File mapCache;
    private volatile Map<Viewport.Tile, Bitmap> mapTiles = Collections.emptyMap();
    private final Map<Viewport.Tile, Long> mapRetry = new HashMap<>();
    private final Map<String, PreviewImage> previews = new LinkedHashMap<>();
    private PreviewServer previewServer;
    private PluginHost host;
    private long previewPublished;

    @Override public void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        try { previewServer = new PreviewServer(); }
        catch (IOException e) { Log.w(TAG, "Editor previews unavailable"); }
        try { mapCache = new File(host.dataDirectory(), "osm-tiles"); }
        catch (UnsupportedOperationException ignored) { mapCache = null; }
        network = Executors.newSingleThreadScheduledExecutor();
        animation = Executors.newSingleThreadScheduledExecutor();
        host.publishCardRenderer("weather", (surface, args) -> new Renderer(surface, false, args));
        host.publishCardRenderer("loop", (surface, args) -> new Renderer(surface, true, args));
        network.scheduleWithFixedDelay(this::refresh, 0, 1, TimeUnit.MINUTES);
    }

    @Override public void stop() {
        if (network != null) network.shutdownNow();
        if (animation != null) animation.shutdownNow();
        if (previewServer != null) try { previewServer.close(); }
        catch (IOException e) { Log.w(TAG, "Preview listener could not close cleanly"); }
        renderers.clear();
    }

    @Override public void configure(Map<String, Object> settings) { }
    @Override public void execute(String command, Map<String, Object> arguments) { }
    @Override public void onEvent(String event, Map<String, Object> payload) { }

    private long lastAttempt;
    private long[] frameTimes = new long[0];
    private Map<Long, String> framePaths = Collections.emptyMap();
    private final Map<String, Long> radarRetry = new HashMap<>();
    /** RainViewer allows 100 requests a minute from one IP address. */
    private final RequestBudget radarBudget = new RequestBudget(90, 60000);
    /** Recent radar tiles as downloaded, so reopening the popup does not request them again. */
    private final Map<String, byte[]> radarFiles = new LinkedHashMap<String, byte[]>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) { return size() > 128; }
    };

    private void refresh() {
        Set<Viewport.Tile> maps = new LinkedHashSet<>(), still = new LinkedHashSet<>(), history = new LinkedHashSet<>();
        Map<String, Viewport> previewViews = new LinkedHashMap<>();
        for (Renderer r : renderers) {
            PreviewRequest request = r.preview;
            if (request != null && previewViews.size() < 8) {
                previewViews.put(request.key, request.view);
                still.addAll(request.view.radarTiles);
                maps.addAll(request.view.mapTiles);
            }
            Viewport view = r.viewport;
            if (view == null) continue;
            (r.loop ? history : still).addAll(view.radarTiles);
            maps.addAll(view.mapTiles);
        }
        if (still.isEmpty() && history.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        if (lastAttempt == 0 || now - lastAttempt >= 290000) {
            lastAttempt = now;
            loadTimeline();
        }
        loadMaps(maps, now);
        loadRadar(still, history, now);
        for (Renderer r : renderers) r.surface.requestFrame();
        if (!Thread.currentThread().isInterrupted()) publishPreviews(previewViews);
    }

    private void publishPreviews(Map<String, Viewport> views) {
        if (previewServer == null || views.isEmpty() || SystemClock.elapsedRealtime() - previewPublished < 150) return;
        List<Frame> frames = timeline;
        boolean changed = false;
        for (Map.Entry<String, Viewport> entry : views.entrySet()) {
            Viewport view = entry.getValue();
            if (!mapTiles.keySet().containsAll(view.mapTiles)) continue;
            Frame frame = frames.isEmpty() ? null : frames.get(frames.size() - 1);
            if (frame != null && !frame.tiles.keySet().containsAll(view.radarTiles)) frame = null;
            long stamp = frame == null ? 0 : frame.time;
            boolean stale = frame != null && Timeline.stale(stamp, System.currentTimeMillis() / 1000);
            PreviewImage prev = previews.get(entry.getKey());
            if (prev != null && (prev.stamp > stamp || (prev.stamp == stamp && prev.stale == stale))) continue;
            if (prev != null) previewServer.remove(prev.url);
            else if (previews.size() >= 8) {
                String oldest = previews.keySet().iterator().next();
                previewServer.remove(previews.remove(oldest).url);
            }
            Bitmap bitmap = Bitmap.createBitmap(480, 320, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(bitmap);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                canvas.drawColor(0xff16212c);
                drawMap(canvas, paint, view, mapTiles, frame);
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)) {
                    String label = frame == null ? "Map preview · Radar unavailable"
                            : "Radar preview · " + Timeline.label(frame.time, TimeZone.getDefault(), false) + (stale ? " · STALE" : "");
                    String credits = frame == null ? "© OpenStreetMap contributors"
                            : "Weather data by RainViewer · © OpenStreetMap contributors";
                    previews.put(entry.getKey(), new PreviewImage(stamp, stale, previewServer.store(png.toByteArray()), label, credits));
                    changed = true;
                }
            } finally { bitmap.recycle(); }
        }
        if (changed) {
            Map<String, Object> urls = new LinkedHashMap<>();
            for (Map.Entry<String, PreviewImage> entry : previews.entrySet()) {
                PreviewImage preview = entry.getValue();
                Map<String, Object> values = new HashMap<>();
                values.put("url", preview.url);
                values.put("label", preview.label);
                values.put("credits", preview.credits);
                urls.put(entry.getKey(), values);
            }
            try {
                host.publishCardData("editor_maps", urls);
                previewPublished = SystemClock.elapsedRealtime();
            } catch (IllegalStateException e) { Log.w(TAG, "Editor preview publication unavailable"); }
        }
    }

    private static final class PreviewImage {
        final long stamp;
        final boolean stale;
        final String url, label, credits;
        PreviewImage(long stamp, boolean stale, String url, String label, String credits) {
            this.stamp = stamp; this.stale = stale; this.url = url; this.label = label; this.credits = credits;
        }
    }

    private static final class PreviewRequest {
        final String key;
        final Viewport view;
        PreviewRequest(String key, Viewport view) { this.key = key; this.view = view; }
    }

    private void loadTimeline() {
        try {
            byte[] body = fetchRadar(INDEX, 65536);
            if (body == null) {
                lastAttempt = 0;
                return;
            }
            JSONObject index = new JSONObject(new String(body, StandardCharsets.UTF_8));
            if (!TILES.equals(index.getString("host"))) throw new IOException("Unexpected tile host");
            JSONArray past = index.getJSONObject("radar").getJSONArray("past");
            if (past.length() > 60) throw new IOException("Unexpected frame count");
            long[] times = new long[past.length()];
            Map<Long, String> paths = new HashMap<>();
            for (int i = 0; i < times.length; i++) {
                JSONObject row = past.getJSONObject(i);
                times[i] = row.getLong("time");
                String path = row.getString("path");
                if (path.matches("/v2/radar/[0-9a-f]{9,64}")) paths.put(times[i], path);
            }
            long[] selected = Timeline.hour(times);
            if (selected.length > 0 && (frameTimes.length == 0 || selected[selected.length - 1] >= frameTimes[frameTimes.length - 1])) {
                frameTimes = selected;
                framePaths = paths;
                radarRetry.clear();
                radarFiles.keySet().removeIf(key -> !paths.containsValue(key.substring(0, key.indexOf("/", 10))));
            }
        } catch (Exception e) {
            Log.w(TAG, "Radar refresh failed: " + e.getClass().getSimpleName());
        }
    }

    private void loadRadar(Set<Viewport.Tile> still, Set<Viewport.Tile> history, long now) {
        Map<Long, Frame> cached = new HashMap<>();
        for (Frame frame : timeline) cached.put(frame.time, frame);
        List<Frame> fresh = new ArrayList<>();
        // Newest first: the still card needs only that frame, so it comes before the loop if requests have to wait.
        for (int i = frameTimes.length - 1; i >= 0; i--) {
            long time = frameTimes[i];
            if (Thread.currentThread().isInterrupted()) return;
            Frame frame = cached.get(time);
            Map<Viewport.Tile, Bitmap> images = frame == null ? new HashMap<>() : new HashMap<>(frame.tiles);
            Set<Viewport.Tile> needed = new LinkedHashSet<>(history);
            if (time == frameTimes[frameTimes.length - 1]) needed.addAll(still);
            images.keySet().retainAll(needed);
            String path = framePaths.get(time);
            if (path == null) continue;
            for (Viewport.Tile tile : needed) {
                if (Thread.currentThread().isInterrupted()) return;
                int pixels = Viewport.radarPixels(tile.z);
                String key = path + "/" + pixels + "/" + tile.path() + "/2/1_1.png";
                if (images.containsKey(tile) || radarRetry.getOrDefault(key, 0L) > now) continue;
                try {
                    byte[] png = radarFiles.get(key);
                    if (png == null) {
                        png = fetchRadar(TILES + key, 524288);
                        if (png == null) continue;
                    }
                    images.put(tile, decodeTile(png, pixels));
                    if (png.length <= 131072) radarFiles.put(key, png);
                }
                catch (IOException e) {
                    radarRetry.put(key, now + 60000);
                    Log.w(TAG, "RainViewer tile unavailable for " + time + ": " + e.getMessage());
                }
            }
            if (!images.isEmpty()) fresh.add(new Frame(time, images));
        }
        Collections.reverse(fresh);
        if (!fresh.isEmpty() && (timeline.isEmpty() || fresh.get(fresh.size() - 1).time >= timeline.get(timeline.size() - 1).time)) {
            timeline = Collections.unmodifiableList(fresh);
        }
    }

    private void loadMaps(Set<Viewport.Tile> wanted, long now) {
        Map<Viewport.Tile, Bitmap> available = new HashMap<>(mapTiles);
        available.keySet().retainAll(wanted);
        for (Viewport.Tile tile : wanted) {
            if (Thread.currentThread().isInterrupted()) return;
            if (available.containsKey(tile) || mapRetry.getOrDefault(tile, 0L) > now) continue;
            try { available.put(tile, loadMapTile(tile)); }
            catch (IOException e) {
                mapRetry.put(tile, now + 60000);
                Log.w(TAG, "Basemap tile unavailable: " + tile.path());
            }
        }
        mapTiles = Collections.unmodifiableMap(available);
    }

    private Bitmap loadMapTile(Viewport.Tile tile) throws IOException {
        String name = tile.path().replace('/', '-');
        File file = mapCache == null ? null : new File(mapCache, name + ".png");
        File tag = mapCache == null ? null : new File(mapCache, name + ".etag");
        long now = System.currentTimeMillis();
        Bitmap cached = null;
        if (file != null && file.isFile()) {
            try { cached = decodeTile(readFile(file, 524288), 256); }
            catch (IOException ignored) { /* Re-fetch a corrupt cache entry. */ }
        }
        if (cached != null && file.lastModified() > now) return cached;
        HttpsURLConnection conn = connect(MAP_TILES + tile.path() + ".png");
        try {
            if (cached != null && tag.isFile()) {
                conn.setRequestProperty("If-None-Match", new String(readFile(tag, 256), StandardCharsets.US_ASCII));
            }
            if (cached != null && conn.getResponseCode() == HttpsURLConnection.HTTP_NOT_MODIFIED) {
                file.setLastModified(expiry(conn, now));
                return cached;
            }
            byte[] png = response(conn, 524288);
            Bitmap bitmap = decodeTile(png, 256);
            String cacheControl = conn.getHeaderField("Cache-Control");
            if (file != null && (cacheControl == null || (!cacheControl.contains("no-store") && !cacheControl.contains("no-cache")))
                    && (mapCache.isDirectory() || mapCache.mkdirs())) {
                String etag = conn.getHeaderField("ETag");
                // Without its old tag, a tile cut short while saving is fetched again in full.
                tag.delete();
                try {
                    writeFile(file, png);
                    if (etag != null && etag.length() <= 256) writeFile(tag, etag.getBytes(StandardCharsets.US_ASCII));
                } catch (IOException e) { Log.w(TAG, "Basemap cache write failed"); }
                file.setLastModified(expiry(conn, now));
            }
            return bitmap;
        } catch (IOException e) {
            // An older map beats a hole in it. The next refresh of this tile tries again.
            if (cached == null) throw e;
            file.setLastModified(now + TimeUnit.MINUTES.toMillis(10));
            return cached;
        } finally { conn.disconnect(); }
    }

    private static long expiry(HttpsURLConnection conn, long now) {
        String cacheControl = conn.getHeaderField("Cache-Control");
        if (cacheControl != null) {
            java.util.regex.Matcher age = java.util.regex.Pattern.compile("(?:^|,)\\s*max-age=(\\d{1,10})").matcher(cacheControl);
            if (age.find()) return now + TimeUnit.SECONDS.toMillis(Long.parseLong(age.group(1)));
        }
        return conn.getHeaderFieldDate("Expires", now + TimeUnit.DAYS.toMillis(7));
    }

    private static byte[] readFile(File file, int max) throws IOException {
        try (InputStream input = new FileInputStream(file)) { return readBytes(input, max); }
    }

    private static void writeFile(File file, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(data); }
    }

    private static Bitmap decodeTile(byte[] png, int pixels) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(png, 0, png.length, opts);
        if (opts.outWidth != pixels || opts.outHeight != pixels || !"image/png".equals(opts.outMimeType)) throw new IOException("Invalid map tile");
        Bitmap bmp = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (bmp == null) throw new IOException("Unreadable map tile");
        return bmp;
    }

    private static HttpsURLConnection connect(String url) throws IOException {
        HttpsURLConnection conn = (HttpsURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(5500);
        conn.setReadTimeout(5500);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        return conn;
    }

    /** Downloads from RainViewer, or returns null when the request has to wait for the rate limit. */
    private byte[] fetchRadar(String url, int max) throws IOException {
        long now = SystemClock.elapsedRealtime();
        if (!radarBudget.take(now)) return null;
        HttpsURLConnection conn = connect(url);
        try {
            if (conn.getResponseCode() == 429) radarBudget.pauseUntil(now + RequestBudget.retryAfterMs(conn.getHeaderField("Retry-After")));
            return response(conn, max);
        }
        finally { conn.disconnect(); }
    }

    private static byte[] response(HttpsURLConnection conn, int max) throws IOException {
        if (conn.getResponseCode() != 200) throw new IOException("HTTP " + conn.getResponseCode());
        try (InputStream input = conn.getInputStream()) { return readBytes(input, max); }
    }

    private static byte[] readBytes(InputStream input, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = input.read(buf)) != -1;) {
            if (out.size() + n > max) throw new IOException("Tile response too large");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static final class Frame {
        final long time;
        final Map<Viewport.Tile, Bitmap> tiles;
        Frame(long time, Map<Viewport.Tile, Bitmap> tiles) {
            this.time = time;
            this.tiles = Collections.unmodifiableMap(tiles);
        }
    }

    private final class Renderer implements CardRenderer {
        final CardSurface surface;
        final boolean loop;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        volatile Viewport viewport;
        volatile PreviewRequest preview;
        Viewport.Location location;
        int drawnWidth, drawnHeight;
        final long opened = SystemClock.elapsedRealtime();
        final ScheduledFuture<?> ticker;
        int lastIndex = Integer.MIN_VALUE;

        Renderer(CardSurface surface, boolean loop, Map<String, Object> args) {
            this.surface = surface;
            this.loop = loop;
            renderers.add(this);
            setArgs(args);
            ticker = loop ? animation.scheduleAtFixedRate(() -> {
                int index = Timeline.index(true, timeline.size(), SystemClock.elapsedRealtime() - opened);
                if (index != lastIndex) {
                    lastIndex = index;
                    surface.requestFrame();
                }
            }, 0, 75, TimeUnit.MILLISECONDS) : null;
        }

        @Override public void onResize(CardSurface surface, int width, int height) { surface.requestFrame(); }
        @Override public void onArgs(CardSurface surface, Map<String, Object> args) {
            setArgs(args);
            surface.requestFrame();
        }
        private void setArgs(Map<String, Object> args) {
            location = Viewport.Location.read(args);
            viewport = null;
            String key = String.valueOf(args.get("preview_key"));
            preview = !loop && location != null && previewServer != null && key.length() <= 64 && key.contains("|")
                    ? new PreviewRequest(key, new Viewport(480, 320, 1.2f, location)) : null;
            if (preview != null && !network.isShutdown()) network.execute(WeatherRadar.this::refresh);
        }
        @Override public void onDestroy() {
            if (ticker != null) ticker.cancel(false);
            renderers.remove(this);
        }

        @Override public void onFrame(CardSurface surface, long timeNanos) {
            Canvas canvas = surface.lockCanvas();
            if (canvas == null) return;
            try {
                canvas.drawColor(0xff16212c);
                int width = canvas.getWidth(), height = canvas.getHeight();
                if (location == null) {
                    paint.setColor(0xfff4f8fc);
                    paint.setTextSize(Math.min(width / 24f, 14 * surface.density()));
                    String help = "Set latitude and longitude in card settings";
                    canvas.drawText(help, Math.max(4, (width - paint.measureText(help)) / 2), height / 2f, paint);
                    return;
                }
                if (viewport == null || drawnWidth != width || drawnHeight != height) {
                    viewport = new Viewport(width, height, surface.density(), location);
                    drawnWidth = width;
                    drawnHeight = height;
                    if (!network.isShutdown()) network.execute(WeatherRadar.this::refresh);
                }
                Viewport view = viewport;
                List<Frame> frames = new ArrayList<>();
                for (Frame candidate : timeline) {
                    if (!Collections.disjoint(candidate.tiles.keySet(), view.radarTiles)) frames.add(candidate);
                }
                Frame frame = frames.isEmpty() ? null : frames.get(Timeline.index(loop, frames.size(), SystemClock.elapsedRealtime() - opened));
                Set<Viewport.Tile> visibleRadar = view.radarTiles;
                drawMap(canvas, paint, view, mapTiles, frame);
                TimeZone zone = TimeZone.getDefault();
                boolean named = loop && frame != null && Timeline.clocksChange(frames.get(0).time, frames.get(frames.size() - 1).time, zone);
                String label = frame == null ? "Waiting for radar" : Timeline.label(frame.time, zone, named);
                if (frame != null && Timeline.stale(frames.get(frames.size() - 1).time, System.currentTimeMillis() / 1000)) label += " · STALE";
                if (frame != null && !frame.tiles.keySet().containsAll(visibleRadar)) label += " · Partial radar";
                float unit = Math.min(surface.density(), width / 330f);
                canvas.scale(unit, unit);
                paint.setColor(0xe616212c);
                paint.setTextSize(16);
                canvas.drawRoundRect(6, 6, 24 + paint.measureText(label), 30, 5, 5, paint);
                paint.setColor(0xfff4f8fc);
                canvas.drawText(label, 14, 24, paint);
                paint.setTextSize(12);
                String credits = "Weather data by RainViewer · © OpenStreetMap contributors";
                float bottom = height / unit - 5;
                paint.setColor(0xe616212c);
                canvas.drawRoundRect(6, bottom - 17, 22 + paint.measureText(credits), bottom, 4, 4, paint);
                paint.setColor(0xfff4f8fc);
                canvas.drawText(credits, 14, bottom - 4, paint);
                if (loop && frames.size() > 1) drawTimeline(canvas, width / unit, bottom, frames, frame, zone, named);
            } finally { surface.unlockCanvasAndPost(canvas); }
        }

        private void drawTimeline(Canvas canvas, float width, float bottom, List<Frame> frames, Frame current, TimeZone zone, boolean named) {
            Frame first = frames.get(0), last = frames.get(frames.size() - 1);
            float left = 18, right = width - 18, y = bottom - 46;
            float playhead = left + (right - left) * Timeline.fraction(first.time, last.time, current.time);
            paint.setColor(0xe616212c);
            canvas.drawRoundRect(6, bottom - 59, width - 6, bottom - 22, 6, 6, paint);
            paint.setColor(0xff94a5b3);
            canvas.drawRect(left, y - 1, right, y + 1, paint);
            paint.setColor(0xff6de1ff);
            canvas.drawRect(left, y - 1, playhead, y + 1, paint);
            paint.setColor(0xffd6e2eb);
            for (Frame frame : frames) {
                float x = left + (right - left) * Timeline.fraction(first.time, last.time, frame.time);
                canvas.drawCircle(x, y, 2, paint);
            }
            paint.setColor(0xff6de1ff);
            canvas.drawCircle(playhead, y, 5, paint);
            paint.setColor(0xfff4f8fc);
            paint.setTextSize(12);
            canvas.drawText(Timeline.label(first.time, zone, named), left, bottom - 27, paint);
            String end = Timeline.label(last.time, zone, named);
            canvas.drawText(end, right - paint.measureText(end), bottom - 27, paint);
        }

    }

    private static void drawMap(Canvas canvas, Paint paint, Viewport view, Map<Viewport.Tile, Bitmap> tiles, Frame frame) {
        canvas.save();
        canvas.scale(view.scale, view.scale);
        canvas.translate(-(float) view.left, -(float) view.top);
        for (Viewport.Tile tile : view.mapTiles) drawTile(canvas, paint, tiles.get(tile), tile, view.tileSize(tile.z));
        if (frame != null) {
            for (Viewport.Tile tile : view.radarTiles) drawTile(canvas, paint, frame.tiles.get(tile), tile, view.tileSize(tile.z));
        }
        paint.setColor(0xfff4f8fc);
        canvas.drawCircle((float) view.x, (float) view.y, 7, paint);
        paint.setColor(0xff1e293b);
        canvas.drawCircle((float) view.x, (float) view.y, 4, paint);
        canvas.restore();
    }

    private static void drawTile(Canvas canvas, Paint paint, Bitmap bitmap, Viewport.Tile tile, int size) {
        if (bitmap == null) return;
        int x = tile.x * size, y = tile.y * size;
        canvas.drawBitmap(bitmap, null, new RectF(x, y, x + size, y + size), paint);
    }
}
