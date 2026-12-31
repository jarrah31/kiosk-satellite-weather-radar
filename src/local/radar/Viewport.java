package local.radar;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** A fixed-scale viewport measured in Web Mercator pixels at the selected zoom. */
final class Viewport {
    private static final float DP_PER_MAP_PIXEL = 5f / 6f;
    final double x, y, left, top;
    final float scale;
    final int zoom;
    final Set<Tile> mapTiles, radarTiles;
    private final double width, height;

    Viewport(int width, int height, float density, Location location) {
        zoom = location.zoom;
        int world = 256 << zoom;
        double sin = Math.sin(Math.toRadians(location.latitude));
        x = world * ((location.longitude + 180) / 360);
        y = world * (0.5 - Math.log((1 + sin) / (1 - sin)) / (4 * Math.PI));
        scale = density * DP_PER_MAP_PIXEL;
        this.width = width / (double) scale;
        this.height = height / (double) scale;
        left = x - this.width / 2;
        top = y - this.height / 2;
        mapTiles = tiles(zoom);
        radarTiles = tiles(zoom > 7 ? 7 : zoom - 1);
    }

    double width() { return width; }
    double height() { return height; }

    /**
     * The size to request a radar tile in. RainViewer's radar stops at zoom 7. Below that, one 512 pixel tile from
     * the zoom before holds the same detail as four 256 pixel tiles, for a quarter of the requests.
     */
    static int radarPixels(int atZoom) { return atZoom == 7 ? 256 : 512; }

    int tileSize(int atZoom) { return 256 << (zoom - atZoom); }

    private Set<Tile> tiles(int atZoom) {
        Set<Tile> visible = new LinkedHashSet<>();
        int size = tileSize(atZoom);
        int right = (int) Math.ceil((left + width) / size);
        int bottom = Math.min(1 << atZoom, (int) Math.ceil((top + height) / size));
        for (int ty = Math.max(0, (int) Math.floor(top / size)); ty < bottom; ty++) {
            for (int tx = (int) Math.floor(left / size); tx < right; tx++) visible.add(new Tile(atZoom, tx, ty));
        }
        return Collections.unmodifiableSet(visible);
    }

    static final class Location {
        final double latitude, longitude;
        final int zoom;
        private Location(double latitude, double longitude, int zoom) {
            this.latitude = latitude; this.longitude = longitude; this.zoom = zoom;
        }
        static Location read(Map<String, Object> args) {
            try {
                double lat = Double.parseDouble(String.valueOf(args.get("latitude")).trim());
                double lon = Double.parseDouble(String.valueOf(args.get("longitude")).trim());
                if (!(Math.abs(lat) <= 85.05112878 && Math.abs(lon) <= 180)) return null;
                Object value = args.get("zoom");
                int zoom = value instanceof Number ? ((Number) value).intValue() : 9;
                return new Location(lat, lon, Math.min(12, Math.max(3, zoom)));
            } catch (NumberFormatException e) { return null; }
        }
    }

    static final class Tile {
        final int z, x, y;
        Tile(int z, int x, int y) { this.z = z; this.x = x; this.y = y; }
        @Override public boolean equals(Object o) {
            if (!(o instanceof Tile)) return false;
            Tile other = (Tile) o;
            return z == other.z && x == other.x && y == other.y;
        }
        @Override public int hashCode() { return (31 * z + x) * 31 + y; }
        String path() { return z + "/" + Math.floorMod(x, 1 << z) + "/" + y; }
    }
}
