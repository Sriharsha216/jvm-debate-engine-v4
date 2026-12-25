package io.jvmdebate.client;

import io.jvmdebate.concurrency.Deadline;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Share one instance across all model calls and HTTP requests. */
public final class InferenceLimiter {
    private final Semaphore slots;
    public InferenceLimiter(int maxConcurrent) {
        if (maxConcurrent < 1) throw new IllegalArgumentException("maxConcurrent");
        slots = new Semaphore(maxConcurrent, true);
    }
    public boolean acquire(Deadline deadline) throws InterruptedException {
        return !deadline.expired() && slots.tryAcquire(deadline.remainingNanos(), TimeUnit.NANOSECONDS);
    }
    public void release() { slots.release(); }
}
