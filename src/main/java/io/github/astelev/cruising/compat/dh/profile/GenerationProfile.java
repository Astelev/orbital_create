package io.github.astelev.cruising.compat.dh.profile;

import io.github.astelev.cruising.CruisingSpeed;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Aggregate only; column timings are batched locally, reporting never runs on generator workers.
 */
public final class GenerationProfile {
  private static final ThreadMXBean CPU = ManagementFactory.getThreadMXBean();
  private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
  private static final ThreadLocal<Columns> COLUMNS = new ThreadLocal<>();
  private static final Map<String, TimingStats> STATS = new ConcurrentHashMap<>();
  private static final Map<Long, Active> ACTIVE = new ConcurrentHashMap<>();
  private static final AtomicLong IDS = new AtomicLong();
  private static long lastReport = System.nanoTime();
  private static final Map<net.minecraft.world.level.chunk.ChunkAccess, Integer> DH_CHUNKS =
      Collections.synchronizedMap(new WeakHashMap<>());

  public static void markChunk(net.minecraft.world.level.chunk.ChunkAccess chunk, boolean enter) {
    synchronized (DH_CHUNKS) {
      if (enter) DH_CHUNKS.merge(chunk, 1, Integer::sum);
      else {
        var n = DH_CHUNKS.get(chunk);
        if (n != null) {
          if (n <= 1) DH_CHUNKS.remove(chunk);
          else DH_CHUNKS.put(chunk, n - 1);
        }
      }
    }
  }

  public static Scope worker(String phase, net.minecraft.world.level.chunk.ChunkAccess chunk) {
    if (!enabled()) return null;
    return enter((DH_CHUNKS.containsKey(chunk) ? "dh_worker." : "minecraft_worker.") + phase);
  }

  public static boolean hasData() {
    return !STATS.isEmpty();
  }

  public static boolean observed(String key) {
    return STATS.containsKey(key);
  }

  public static boolean enabled() {
    return !GenerationDiagnostics.suspended()
        && (GenerationDiagnostics.forced()
            || ProgressiveConfig.SPEC.isLoaded() && ProgressiveConfig.PROFILE.getAsBoolean());
  }

  private static long cpu() {
    return CPU.isCurrentThreadCpuTimeSupported() && CPU.isThreadCpuTimeEnabled()
        ? CPU.getCurrentThreadCpuTime()
        : -1;
  }

  public static Scope enter(String stage) {
    if (!enabled()) return null;
    GenerationDiagnostics.ensureReporter();
    var s = new Scope(stage, CURRENT.get());
    CURRENT.set(s);
    return s;
  }

  public static long asyncStart() {
    if (!enabled()) return 0;
    GenerationDiagnostics.ensureReporter();
    return System.nanoTime();
  }

  public static void asyncEnd(String stage, long start) {
    asyncEnd(stage, start, false);
  }

  public static void asyncEnd(String stage, long start, boolean failed) {
    if (start != 0) record(stage, System.nanoTime() - start, 0, -1, 0, failed ? 1 : 0);
  }

  public static void queueWait(long start) {
    if (start != 0)
      record("async.queue_before_dispatch", Math.max(0, System.nanoTime() - start), 0, -1, 0, 0);
  }

  public static long active(String stage) {
    long id = IDS.incrementAndGet();
    if (ACTIVE.size() < 512)
      ACTIVE.put(id, new Active(stage, System.nanoTime(), Thread.currentThread().getName()));
    return id;
  }

  public static void inactive(long id) {
    ACTIVE.remove(id);
  }

  private record Active(String stage, long start, String thread) {}

  public static final class Scope implements AutoCloseable {
    final String stage;
    final Scope parent;
    final long wall = System.nanoTime(), cpu = cpu(), id;
    long childWall, childCpu;

    private Scope(String stage, Scope parent) {
      this.stage = stage;
      this.parent = parent;
      id = parent == null ? active(stage) : 0;
    }

    @Override
    public void close() {
      long elapsed = System.nanoTime() - wall, endCpu = cpu();
      long used = cpu >= 0 && endCpu >= 0 ? endCpu - cpu : -1;
      CURRENT.set(parent);
      if (parent == null) {
        CURRENT.remove();
        inactive(id);
      } else {
        parent.childWall += elapsed;
        if (used >= 0) parent.childCpu += used;
      }
      record(
          stage,
          elapsed,
          Math.max(0, elapsed - childWall),
          used,
          used < 0 ? 0 : Math.max(0, used - childCpu),
          0);
    }
  }

  private static void record(
      String name, long wall, long selfWall, long cpu, long selfCpu, long errors) {
    STATS
        .computeIfAbsent(name, k -> new TimingStats())
        .add(1, wall, selfWall, cpu, selfCpu, wall, errors);
  }

  public enum ColumnPhase {
    HEIGHT,
    BIOME,
    MATERIAL,
    STRUCTURES,
    FEATURES,
    CANOPY
  }

  public static Columns columns(int detail) {
    if (!enabled()) return null;
    var c = new Columns(detail, COLUMNS.get());
    COLUMNS.set(c);
    return c;
  }

  public static long columnStart() {
    return COLUMNS.get() == null ? 0 : System.nanoTime();
  }

  public static void columnEnd(ColumnPhase phase, long start) {
    if (start != 0) {
      var c = COLUMNS.get();
      if (c != null) {
        long elapsed = System.nanoTime() - start;
        int i = phase.ordinal();
        c.count[i]++;
        c.wall[i] += elapsed;
        c.max[i] = Math.max(c.max[i], elapsed);
      }
    }
  }

  public static final class Columns implements AutoCloseable {
    private final int detail;
    private final Columns parent;
    private final long[] count = new long[ColumnPhase.values().length],
        wall = count.clone(),
        max = count.clone();

    private Columns(int detail, Columns parent) {
      this.detail = detail;
      this.parent = parent;
    }

    @Override
    public void close() {
      COLUMNS.set(parent);
      if (parent == null) COLUMNS.remove();
      for (var phase : ColumnPhase.values()) {
        int i = phase.ordinal();
        if (count[i] > 0)
          STATS
              .computeIfAbsent(
                  "rough.detail_" + detail + "." + phase.name().toLowerCase(Locale.ROOT),
                  k -> new TimingStats())
              .add(count[i], wall[i], 0, -1, 0, max[i], 0);
      }
    }
  }

  public static synchronized void report(boolean force) {
    if (!enabled() && STATS.isEmpty()) return;
    long now = System.nanoTime(), windowMs = (now - lastReport) / 1_000_000;
    lastReport = now;
    var lines = new ArrayList<String>();
    lines.add(
        "[CRUISING-GEN-PROFILE] windowEndEpochMs="
            + System.currentTimeMillis()
            + " windowMs="
            + windowMs
            + " nested/parallel rows overlap; async includes waiting; column substeps overlap"
            + " parent scopes; p95 is histogram upper bound");
    new TreeMap<>(STATS)
        .forEach(
            (key, stats) -> {
              var s = stats.drain();
              if (s.count() == 0) return;
              lines.add(
                  String.format(
                      Locale.ROOT,
                      "[CRUISING-GEN-PROFILE] %s n=%d totalWallMs=%.2f avgWallMs=%.3f"
                          + " maxWallMs=%.3f p95UpperMs=%.3f histogramN=%d selfWallMs=%.2f"
                          + " threadCpuMs=%.2f selfThreadCpuMs=%.2f cpuSamples=%d failures=%d",
                      key,
                      s.count(),
                      s.wall() / 1e6,
                      s.wall() / 1e6 / s.count(),
                      s.max() / 1e6,
                      s.p95UpperNanos() / 1e6,
                      s.histogramSamples(),
                      s.selfWall() / 1e6,
                      s.cpu() / 1e6,
                      s.selfCpu() / 1e6,
                      s.cpuSamples(),
                      s.failures()));
            });
    ACTIVE.values().stream()
        .sorted(Comparator.comparingLong(Active::start))
        .limit(5)
        .forEach(
            a ->
                lines.add(
                    "[CRUISING-GEN-PROFILE] inFlight stage="
                        + a.stage
                        + " ageMs="
                        + (now - a.start) / 1_000_000
                        + " dispatchThread="
                        + a.thread));
    if (lines.size() > 1 || force) {
      lines.forEach(CruisingSpeed.LOGGER::info);
      GenerationDiagnostics.append(lines);
    }
  }

  private GenerationProfile() {}
}
