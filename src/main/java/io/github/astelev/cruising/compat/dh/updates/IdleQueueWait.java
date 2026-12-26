package io.github.astelev.cruising.compat.dh.updates;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** A short retry for an idle background consumer; incoming work uses its existing notifier. */
public final class IdleQueueWait {
  public static final long MAX_RECHECK_NANOS = TimeUnit.MILLISECONDS.toNanos(10);

  public static long retryNanos(long now, long firstQueued, long debounce) {
    long age = now - firstQueued;
    if (age < 0 || age >= debounce) return MAX_RECHECK_NANOS;
    return Math.min(debounce - age, MAX_RECHECK_NANOS);
  }

  /** Evaluate queue state under the same monitor producers notify, avoiding missed arrivals. */
  public static boolean await(Object notifier, LongSupplier delayUnderLock)
      throws InterruptedException {
    synchronized (notifier) {
      long nanos = delayUnderLock.getAsLong();
      if (nanos <= 0) return false;
      TimeUnit.NANOSECONDS.timedWait(notifier, nanos);
      return true;
    }
  }

  private IdleQueueWait() {}
}
