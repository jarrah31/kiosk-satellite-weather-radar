package local.radar;

import java.util.Arrays;
import java.util.TimeZone;

public final class TimelineTest {
    private static void check(boolean result) {
        if (!result) throw new AssertionError();
    }

    public static void main(String[] args) {
        check(Arrays.equals(Timeline.hour(new long[]{4800, 1200, 1199, 4200, 4800}),
                new long[]{1200, 4200, 4800}));
        check(Timeline.hour(new long[0]).length == 0);
        check(Timeline.index(false, 7, 0) == 6 && Timeline.index(false, 7, 100000) == 6);
        check(Timeline.index(true, 7, 0) == 0 && Timeline.index(true, 7, 450) == 1);
        check(Timeline.index(true, 7, 2699) == 5 && Timeline.index(true, 7, 2700) == 6);
        check(Timeline.index(true, 7, 3999) == 6 && Timeline.index(true, 7, 4000) == 0);
        check(Timeline.index(true, 0, 0) == -1 && Timeline.index(true, 1, 1000) == 0);
        check(!Timeline.stale(4800, 6000) && Timeline.stale(4800, 6001));
        check(Timeline.fraction(1200, 4800, 1200) == 0f);
        check(Timeline.fraction(1200, 4800, 4800) == 1f);
        check(Timeline.fraction(1200, 4800, 2100) == 0.25f);
        check(Timeline.fraction(1200, 4800, 3000) == 0.5f);
        check(Timeline.fraction(1200, 1200, 1200) == 0f);
        TimeZone london = TimeZone.getTimeZone("Europe/London"), newYork = TimeZone.getTimeZone("America/New_York");
        TimeZone kathmandu = TimeZone.getTimeZone("Asia/Kathmandu");
        long july = 1782910800L; // 2026-07-01 13:00 UTC
        check(Timeline.label(july, london, false).equals("14:00") && Timeline.label(july, newYork, false).equals("09:00"));
        check(Timeline.label(july, kathmandu, false).equals("18:45"));
        // The hour across local midnight.
        long midnight = 1782860400L; // 2026-06-30 23:00 UTC
        check(Timeline.label(midnight - 1800, london, false).equals("23:30"));
        check(Timeline.label(midnight, london, false).equals("00:00") && Timeline.label(midnight + 1800, london, false).equals("00:30"));
        check(!Timeline.clocksChange(midnight - 1800, midnight + 1800, london));
        // Clocks back at 2026-10-25 01:00 UTC: 01:30 happens twice, so the zone tells them apart.
        long back = 1792890000L;
        check(Timeline.clocksChange(back - 1800, back + 1800, london));
        check(Timeline.label(back - 1800, london, true).equals("01:30 BST") && Timeline.label(back + 1800, london, true).equals("01:30 GMT"));
        // Clocks forward at 2026-03-29 01:00 UTC: 00:30 is followed by 02:30.
        long forward = 1774746000L;
        check(Timeline.clocksChange(forward - 1800, forward + 1800, london));
        check(Timeline.label(forward - 1800, london, true).equals("00:30 GMT") && Timeline.label(forward + 1800, london, true).equals("02:30 BST"));
        System.out.println("Weather Radar timeline tests passed");
    }
}
