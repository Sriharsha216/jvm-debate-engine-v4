package io.jvmdebate.telemetry;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import jdk.jfr.consumer.RecordingStream;

/** Phase-one JVM-only guard. Cgroup integration is deliberately left to module 3. */
public final class JvmPressureMonitor implements BooleanSupplier, AutoCloseable {
    private final double maxHeapRatio;
    private final long recentPauseNanos;
    private final RecordingStream stream;
    private volatile long lastSeverePause = Long.MIN_VALUE;

    public JvmPressureMonitor(double maxHeapRatio, Duration severePause, Duration pauseWindow, boolean liveJfr) {
        if (!(maxHeapRatio > 0 && maxHeapRatio <= 1)
                || severePause.isNegative() || pauseWindow.isNegative()) throw new IllegalArgumentException();
        this.maxHeapRatio = maxHeapRatio;
        this.recentPauseNanos = pauseWindow.toNanos();
        if (liveJfr) {
            stream = new RecordingStream();
            stream.enable("jdk.GCPhasePause").withThreshold(severePause);
            stream.onEvent("jdk.GCPhasePause", e -> {
                if (e.getDuration().compareTo(severePause) >= 0)
                    lastSeverePause = System.nanoTime();
            });
            stream.startAsync();
        } else stream = null;
    }

    @Override public boolean getAsBoolean() {
        var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        boolean heapHigh = heap.getMax() > 0 && (double) heap.getUsed()/heap.getMax() >= maxHeapRatio;
        long pause = lastSeverePause;
        return heapHigh || (pause != Long.MIN_VALUE && System.nanoTime()-pause < recentPauseNanos);
    }

    @Override public void close() { if (stream != null) stream.close(); }
}
