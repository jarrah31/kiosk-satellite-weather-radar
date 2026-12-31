package local.radar;

public final class ViewportTest {
    private static void check(boolean result) {
        if (!result) throw new AssertionError();
    }

    public static void main(String[] args) {
        check(Viewport.Location.read(java.util.Collections.emptyMap()) == null);
        java.util.Map<String, Object> settings = new java.util.HashMap<>();
        settings.put("latitude", "0");
        settings.put("longitude", " 0 ");
        settings.put("zoom", 9);
        Viewport.Location location = Viewport.Location.read(settings);
        Viewport compact = new Viewport(600, 338, 1.5f, location);
        Viewport tall = new Viewport(600, 550, 1.5f, location);
        Viewport wide = new Viewport(900, 338, 1.5f, location);
        check(compact.scale == tall.scale && compact.scale == wide.scale);
        check(compact.width() == tall.width() && tall.height() > compact.height());
        check(compact.height() == wide.height() && wide.width() > compact.width());
        Viewport sameDp = new Viewport(400, 225, 1f, location);
        check(Math.abs(compact.width() - sameDp.width()) < 0.001);
        check(compact.left + compact.width() / 2 == compact.x && compact.x == 65536);
        check(tall.top + tall.height() / 2 == tall.y && tall.y == 65536);
        check(compact.mapTiles.contains(new Viewport.Tile(9, 256, 256)));
        check(compact.radarTiles.contains(new Viewport.Tile(7, 64, 64)) && compact.tileSize(7) == 1024);
        Viewport popup = new Viewport(1068, 525, 1.5f, location);
        check(popup.scale == compact.scale && popup.width() > 480 && popup.height() > 320);
        check(popup.mapTiles.size() > compact.mapTiles.size());
        settings.put("zoom", 5);
        Viewport zoomedOut = new Viewport(600, 338, 1.5f, Viewport.Location.read(settings));
        check(zoomedOut.tileSize(4) == 512 && zoomedOut.radarTiles.contains(new Viewport.Tile(4, 8, 8)));
        check(Viewport.radarPixels(4) == 512 && Viewport.radarPixels(7) == 256);
        for (int zoom = 3; zoom <= 12; zoom++) {
            settings.put("zoom", zoom);
            Viewport tallest = new Viewport(1068, 1200, 1.5f, Viewport.Location.read(settings));
            check(tallest.radarTiles.stream().allMatch(tile -> tile.z == (tallest.zoom > 7 ? 7 : tallest.zoom - 1)));
            check(tallest.radarTiles.size() * 7 < 90);
        }
        settings.put("zoom", 5);
        settings.put("longitude", "180");
        Viewport edge = new Viewport(600, 338, 1.5f, Viewport.Location.read(settings));
        check(edge.mapTiles.stream().anyMatch(tile -> tile.x == 32 && tile.path().startsWith("5/0/")));
        settings.put("latitude", "90");
        check(Viewport.Location.read(settings) == null);
        settings.put("latitude", "NaN");
        check(Viewport.Location.read(settings) == null);
        System.out.println("Viewport tests passed: resizing reveals more map at fixed scale");
    }
}
