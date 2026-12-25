package io.jvmdebate.concurrency;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** Convert the external wall deadline once; elapsed time uses the monotonic clock. */
public record Deadline(long endNanos) {
    public static Deadline after(Duration budget) {
        Objects.requireNonNull(budget);
        if (budget.isNegative() || budget.compareTo(Duration.ofDays(1)) > 0)
            throw new IllegalArgumentException("Budget must be between 0 and 1 day");
        return new Deadline(System.nanoTime() + budget.toNanos());
    }

    public static Deadline until(Instant deadline) {
        Duration d = Duration.between(Instant.now(), deadline);
        return after(d.isNegative() ? Duration.ZERO : d);
    }

    public long remainingNanos() { return Math.max(0L, endNanos - System.nanoTime()); }
    public Duration remaining() { return Duration.ofNanos(remainingNanos()); }
    public long remainingMillis() { return TimeUnit.NANOSECONDS.toMillis(remainingNanos()); }
    public boolean expired() { return remainingNanos() == 0; }

    public Deadline reserve(Duration duration) {
        if (duration.isNegative() || duration.compareTo(Duration.ofDays(1)) > 0)
            throw new IllegalArgumentException("Invalid reserve");
        return new Deadline(endNanos - duration.toNanos());
    }
}
