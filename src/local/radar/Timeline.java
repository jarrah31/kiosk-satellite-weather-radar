package local.radar;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

final class Timeline {
    static long[] hour(long[] timestamps) {
        if (timestamps.length == 0) return timestamps;
        long last = Arrays.stream(timestamps).max().getAsLong();
        return Arrays.stream(timestamps).filter(t -> t >= last - 3600).distinct().sorted().toArray();
    }

    static int index(boolean animate, int count, long elapsedMs) {
        if (count < 2 || !animate) return count - 1;
        long preceding = (count - 1) * 450L;
        return (int) Math.min(count - 1, (elapsedMs % (preceding + 1300)) / 450);
    }

    static float fraction(long start, long end, long time) {
        return end <= start ? 0f : (time - start) / (float) (end - start);
    }

    /** A frame's time of day in {@code zone}, with the zone's short name when {@code named}. */
    static String label(long time, TimeZone zone, boolean named) {
        SimpleDateFormat format = new SimpleDateFormat(named ? "HH:mm z" : "HH:mm", Locale.UK);
        format.setTimeZone(zone);
        return format.format(new Date(time * 1000));
    }

    /** Whether the clocks change between two frames, which can make plain times repeat or skip. */
    static boolean clocksChange(long start, long end, TimeZone zone) {
        return zone.getOffset(start * 1000) != zone.getOffset(end * 1000);
    }

    static boolean stale(long frame, long now) { return now - frame > 1200; }
}
