package io.github.astelev.cruising.compat.dh.profile;

/** Coherent per-stage windows. Histograms use upper bounds in powers of two microseconds. */
public final class TimingStats {
  private long count, wall, selfWall, cpu, selfCpu, cpuSamples, max, failures;
  private final long[] histogram = new long[48];

  public synchronized void add(
      long samples, long elapsed, long own, long usedCpu, long ownCpu, long peak, long errors) {
    if (samples <= 0) return;
    count += samples;
    wall += elapsed;
    selfWall += own;
    failures += errors;
    max = Math.max(max, peak);
    if (usedCpu >= 0) {
      cpuSamples += samples;
      cpu += usedCpu;
      selfCpu += ownCpu;
    }
    // Batched column measurements have no per-call histogram: mark them separately.
    if (samples == 1) histogram[bucket(elapsed)]++;
  }

  static int bucket(long nanos) {
    long micros = Math.max(1, (nanos + 999) / 1000);
    return Math.min(47, 64 - Long.numberOfLeadingZeros(micros - 1));
  }

  public synchronized Snapshot drain() {
    long histogramCount = 0;
    for (long n : histogram) histogramCount += n;
    long target = (histogramCount * 95 + 99) / 100, seen = 0, p95 = 0;
    for (int i = 0; i < histogram.length; i++) {
      seen += histogram[i];
      if (target > 0 && seen >= target) {
        p95 = (1L << i) * 1000;
        break;
      }
    }
    var result =
        new Snapshot(
            count, wall, selfWall, cpu, selfCpu, cpuSamples, max, failures, p95, histogramCount);
    count = wall = selfWall = cpu = selfCpu = cpuSamples = max = failures = 0;
    java.util.Arrays.fill(histogram, 0);
    return result;
  }

  public record Snapshot(
      long count,
      long wall,
      long selfWall,
      long cpu,
      long selfCpu,
      long cpuSamples,
      long max,
      long failures,
      long p95UpperNanos,
      long histogramSamples) {}
}
