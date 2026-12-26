package io.github.astelev.cruising.compat.dh.profile;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class TimingStatsTest {
  @Test
  void snapshotSeparatesCpuWaitFailuresAndResetsAllFields() {
    var stats = new TimingStats();
    stats.add(1, 1_000_000, 800_000, 400_000, 300_000, 1_000_000, 0);
    stats.add(1, 4_000_000, 0, -1, 0, 4_000_000, 1);
    var s = stats.drain();
    assertEquals(2, s.count());
    assertEquals(5_000_000, s.wall());
    assertEquals(800_000, s.selfWall());
    assertEquals(400_000, s.cpu());
    assertEquals(300_000, s.selfCpu());
    assertEquals(1, s.cpuSamples());
    assertEquals(4_000_000, s.max());
    assertEquals(1, s.failures());
    assertEquals(4_096_000, s.p95UpperNanos());
    assertEquals(0, stats.drain().count());
    assertEquals(0, stats.drain().max());
  }

  @Test
  void batchedColumnsDoNotInventPercentilesOrCpuSamples() {
    var stats = new TimingStats();
    stats.add(4096, 12_000_000, 0, -1, 0, 6000, 0);
    var s = stats.drain();
    assertEquals(4096, s.count());
    assertEquals(6000, s.max());
    assertEquals(0, s.histogramSamples());
    assertEquals(0, s.p95UpperNanos());
    assertEquals(0, s.cpuSamples());
  }

  @Test
  void histogramBoundsCoverZeroAndLongStalls() {
    assertEquals(0, TimingStats.bucket(0));
    assertEquals(0, TimingStats.bucket(1));
    assertEquals(0, TimingStats.bucket(1000));
    assertEquals(1, TimingStats.bucket(1001));
    long nanos = TimeUnit.MINUTES.toNanos(10);
    int bucket = TimingStats.bucket(nanos);
    assertTrue((1L << bucket) * 1000 >= nanos);
    assertTrue((1L << (bucket - 1)) * 1000 < nanos);
  }

  @Test
  void concurrentUpdatesAndDrainsPreserveEverySample() throws Exception {
    var stats = new TimingStats();
    var executor = Executors.newFixedThreadPool(4);
    try {
      var futures = new java.util.ArrayList<Future<?>>();
      for (int t = 0; t < 4; t++)
        futures.add(
            executor.submit(
                () -> {
                  for (int i = 0; i < 2000; i++) stats.add(1, 2000, 1000, 1000, 500, 2000, 0);
                }));
      long count = 0, wall = 0;
      while (futures.stream().anyMatch(f -> !f.isDone())) {
        var s = stats.drain();
        count += s.count();
        wall += s.wall();
        Thread.yield();
      }
      for (var f : futures) f.get();
      var s = stats.drain();
      count += s.count();
      wall += s.wall();
      assertEquals(8000, count);
      assertEquals(16_000_000, wall);
    } finally {
      executor.shutdownNow();
    }
  }
}
