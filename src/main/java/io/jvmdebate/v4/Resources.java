package io.jvmdebate.v4;

import com.sun.management.OperatingSystemMXBean;
import io.jvmdebate.telemetry.MemoryGuardrail;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Conservative admission using the smallest known headroom on this machine. */
public final class Resources {
  public record Snapshot(
      long availableMiB,
      long containerMiB,
      double heapRatio,
      long ollamaRssMiB,
      double systemCpu,
      String pressure) {
    boolean blocked() {
      return pressure.equals("CRITICAL");
    }

    boolean optional() {
      return pressure.equals("NORMAL");
    }
  }

  private static final long M = 1024 * 1024;
  private static final OperatingSystemMXBean OS =
      (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

  static long read(Path path) {
    try {
      return Long.parseLong(Files.readString(path).strip());
    } catch (Exception e) {
      return -1;
    }
  }

  static long headroom(Path root) {
    for (String[] f :
        List.of(
            new String[] {"memory.max", "memory.current"},
            new String[] {"memory/memory.limit_in_bytes", "memory/memory.usage_in_bytes"})) {
      long max = read(root.resolve(f[0])), used = read(root.resolve(f[1]));
      if (max > 0 && max < (1L << 60) && used >= 0) return Math.max(0, max - used);
    }
    return -1;
  }

  private static long rss() {
    if (!Files.isDirectory(Path.of("/proc"))) return -1;
    try (var ps = ProcessHandle.allProcesses()) {
      return ps.filter(
                  p -> p.info().command().orElse("").toLowerCase(Locale.ROOT).contains("ollama"))
              .mapToLong(
                  p -> {
                    try (var lines = Files.lines(Path.of("/proc", p.pid() + "", "status"))) {
                      return lines
                          .filter(s -> s.startsWith("VmRSS:"))
                          .mapToLong(s -> Long.parseLong(s.split("\\s+")[1]))
                          .findFirst()
                          .orElse(0);
                    } catch (Exception e) {
                      return 0;
                    }
                  })
              .sum()
          / 1024;
    } catch (Exception e) {
      return -1;
    }
  }

  private volatile long last;
  private volatile Snapshot cached;

  public synchronized Snapshot sample() {
    if (cached != null && System.nanoTime() - last < 250_000_000L) return cached;
    var r = Runtime.getRuntime();
    double heap = (r.totalMemory() - r.freeMemory()) / (double) r.maxMemory();
    long free = OS.getFreeMemorySize(), group = headroom(Path.of("/sys/fs/cgroup"));
    try (var lines = Files.lines(Path.of("/proc/meminfo"))) {
      free =
          lines
              .filter(l -> l.startsWith("MemAvailable:"))
              .mapToLong(l -> Long.parseLong(l.split("\\s+")[1]) * 1024)
              .findFirst()
              .orElse(free);
    } catch (Exception ignored) {
    }
    if (group >= 0) free = Math.min(free, group);
    double cpu = OS.getCpuLoad();
    cached =
        new Snapshot(
            free / M,
            group < 0 ? -1 : group / M,
            heap,
            rss(),
            cpu,
            MemoryGuardrail.classify(free, heap).name());
    last = System.nanoTime();
    return cached;
  }
}
