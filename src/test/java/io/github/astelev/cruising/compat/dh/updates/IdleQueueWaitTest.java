package io.github.astelev.cruising.compat.dh.updates;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;

class IdleQueueWaitTest {
  private static final long DEBOUNCE = TimeUnit.MILLISECONDS.toNanos(250);

  @Test
  void pendingDebounceUsesShortChecksAndAnExactFinalRemainder() {
    long queued = 1_000_000_000L;
    assertEquals(
        IdleQueueWait.MAX_RECHECK_NANOS, IdleQueueWait.retryNanos(queued, queued, DEBOUNCE));
    assertEquals(
        TimeUnit.MILLISECONDS.toNanos(3),
        IdleQueueWait.retryNanos(
            queued + DEBOUNCE - TimeUnit.MILLISECONDS.toNanos(3), queued, DEBOUNCE));
  }

  @Test
  void blockedExecutorOrRejectedSubmissionHasBoundedRetry() {
    long queued = 1_000_000_000L;
    assertEquals(
        IdleQueueWait.MAX_RECHECK_NANOS,
        IdleQueueWait.retryNanos(queued + DEBOUNCE, queued, DEBOUNCE));
    assertEquals(
        IdleQueueWait.MAX_RECHECK_NANOS,
        IdleQueueWait.retryNanos(queued + TimeUnit.DAYS.toNanos(1), queued, DEBOUNCE));
  }

  @Test
  void handlesNanoTimeWrapAndFutureTimestamps() {
    long queued = Long.MAX_VALUE - 100_000, now = queued + 200_000;
    assertEquals(100_000, IdleQueueWait.retryNanos(now, queued, 300_000));
    assertEquals(IdleQueueWait.MAX_RECHECK_NANOS, IdleQueueWait.retryNanos(10, 20, DEBOUNCE));
  }

  @Test
  void immediateWorkSkipsWaitingAndStateIsCheckedInsideNotifier() throws Exception {
    var notifier = new Object();
    assertFalse(
        IdleQueueWait.await(
            notifier,
            () -> {
              assertTrue(Thread.holdsLock(notifier));
              return 0;
            }));
  }

  @Test
  void arrivalBetweenCheckingAndWaitingCannotLoseNotification() throws Exception {
    var monitor = new Object();
    var evaluated = new CountDownLatch(1);
    var completed = new CountDownLatch(1);
    var error = new AtomicReference<Throwable>();
    Thread consumer =
        new Thread(
            () -> {
              try {
                assertTrue(
                    IdleQueueWait.await(
                        monitor,
                        () -> {
                          evaluated.countDown();
                          return TimeUnit.SECONDS.toNanos(30);
                        }));
              } catch (Throwable e) {
                error.set(e);
              } finally {
                completed.countDown();
              }
            });
    consumer.start();
    try {
      assertTrue(evaluated.await(3, TimeUnit.SECONDS));
      // Acquiring the monitor cannot pass between condition evaluation and wait's release.
      synchronized (monitor) {
        monitor.notifyAll();
      }
      assertTrue(completed.await(3, TimeUnit.SECONDS));
      assertNull(error.get());
    } finally {
      consumer.interrupt();
      consumer.join(3000);
      assertFalse(consumer.isAlive());
    }
  }

  @Test
  void interruptStopsTheWaitingConsumerPromptly() throws Exception {
    var evaluated = new CountDownLatch(1);
    var interrupted = new AtomicBoolean();
    Thread consumer =
        new Thread(
            () -> {
              try {
                IdleQueueWait.await(
                    new Object(),
                    () -> {
                      evaluated.countDown();
                      return TimeUnit.SECONDS.toNanos(30);
                    });
              } catch (InterruptedException expected) {
                interrupted.set(true);
              }
            });
    consumer.start();
    try {
      assertTrue(evaluated.await(3, TimeUnit.SECONDS));
      consumer.interrupt();
      consumer.join(3000);
      assertFalse(consumer.isAlive());
      assertTrue(interrupted.get());
    } finally {
      consumer.interrupt();
      consumer.join(3000);
    }
  }

  @Test
  void backpressureRetryExpiresWithoutAProducerNotification() throws Exception {
    long start = System.nanoTime();
    assertTrue(IdleQueueWait.await(new Object(), () -> IdleQueueWait.MAX_RECHECK_NANOS));
    assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(3));
  }
}
