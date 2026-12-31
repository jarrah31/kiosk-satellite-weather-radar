package local.radar;

import java.util.ArrayDeque;

/** Keeps requests to one provider under a limit for any rolling window. Not thread-safe. */
final class RequestBudget {
    private final int limit;
    private final long windowMs;
    private final ArrayDeque<Long> sent = new ArrayDeque<>();
    private long pausedUntil = Long.MIN_VALUE;

    RequestBudget(int limit, long windowMs) { this.limit = limit; this.windowMs = windowMs; }

    /** Counts one request and returns true, or returns false when it has to wait. */
    boolean take(long now) {
        if (now < pausedUntil) return false;
        while (!sent.isEmpty() && now - sent.peekFirst() >= windowMs) sent.removeFirst();
        if (sent.size() >= limit) return false;
        sent.addLast(now);
        return true;
    }

    /** Stops every request until {@code time}, for example after the provider answers 429. */
    void pauseUntil(long time) { pausedUntil = Math.max(pausedUntil, time); }

    /** The pause a Retry-After header in seconds asks for, kept between one minute and one hour. */
    static long retryAfterMs(String header) {
        long seconds = 60;
        try { if (header != null) seconds = Long.parseLong(header.trim()); }
        catch (NumberFormatException ignored) { /* An HTTP date falls back to a minute. */ }
        return Math.min(3600, Math.max(60, seconds)) * 1000;
    }
}
