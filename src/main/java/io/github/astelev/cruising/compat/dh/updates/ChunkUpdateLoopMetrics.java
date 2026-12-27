package io.github.astelev.cruising.compat.dh.updates;

/** Read-only counters for comparing the real DH worker, without per-chunk logging. */
public interface ChunkUpdateLoopMetrics {
  long cruising$updatePasses();

  long cruising$updateWorkPasses();

  long cruising$updateWaits();

  Thread cruising$updateThread();
}
