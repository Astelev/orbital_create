package io.github.astelev.cruising.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkPosQueue;
import com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateData;
import com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager;
import com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig;
import io.github.astelev.cruising.compat.dh.updates.ChunkUpdateLoopMetrics;
import io.github.astelev.cruising.compat.dh.updates.IdleQueueWait;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** Keep DH's processing/debounce/backpressure; only its own queue worker waits when stalled. */
@Pseudo
@Mixin(
    targets = "com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager",
    remap = false)
public abstract class ChunkUpdateIdleWaitMixin implements ChunkUpdateLoopMetrics {
  @Shadow @Final private Object queueThreadNotifier;
  @Shadow @Final public ChunkPosQueue updateQueue;
  @Shadow @Final public ChunkPosQueue preUpdateQueue;
  @Shadow @Final public static long UPDATE_DEBOUNCE_NANOS;

  @Unique private Thread cruising$processingThread;
  @Unique private boolean cruising$madeProgress;
  @Unique private volatile Thread cruising$loopThread;
  @Unique private volatile long cruising$passes, cruising$workPasses, cruising$waits;

  @Override
  public long cruising$updatePasses() {
    return cruising$passes;
  }

  @Override
  public long cruising$updateWorkPasses() {
    return cruising$workPasses;
  }

  @Override
  public long cruising$updateWaits() {
    return cruising$waits;
  }

  @Override
  public Thread cruising$updateThread() {
    return cruising$loopThread;
  }

  @Unique
  private static boolean cruising$enabled() {
    return !ProgressiveConfig.SPEC.isLoaded()
        || ProgressiveConfig.CHUNK_UPDATE_IDLE_WAIT.getAsBoolean();
  }

  @WrapOperation(
      method = "runQueueingLoop",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/seibel/distanthorizons/core/api/internal/chunkUpdating/ChunkUpdateQueueManager;processQueue()V"))
  private void cruising$processOrWait(ChunkUpdateQueueManager manager, Operation<Void> original)
      throws InterruptedException {
    cruising$loopThread = Thread.currentThread();
    cruising$processingThread = Thread.currentThread();
    cruising$madeProgress = false;
    cruising$passes++;
    try {
      original.call(manager);
    } finally {
      cruising$processingThread = null;
    }
    if (cruising$madeProgress) {
      cruising$workPasses++;
      return;
    }
    if (!cruising$enabled()) return;
    if (IdleQueueWait.await(
        queueThreadNotifier,
        () -> {
          if (!cruising$enabled() || !preUpdateQueue.isEmpty()) return 0;
          var next = updateQueue.peekClosest();
          return next == null
              ? 0
              : IdleQueueWait.retryNanos(
                  System.nanoTime(), next.firstQueuedNanoTime, UPDATE_DEBOUNCE_NANOS);
        })) cruising$waits++;
  }

  @WrapOperation(
      method = "processQueuedChunkPreUpdate",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/seibel/distanthorizons/core/api/internal/chunkUpdating/ChunkPosQueue;popClosest()Lcom/seibel/distanthorizons/core/api/internal/chunkUpdating/ChunkUpdateData;"))
  private ChunkUpdateData cruising$preUpdateProgress(
      ChunkPosQueue queue, Operation<ChunkUpdateData> original) {
    var data = original.call(queue);
    if (data != null && Thread.currentThread() == cruising$processingThread)
      cruising$madeProgress = true;
    return data;
  }

  @WrapOperation(
      method = "tryDispatchReadyChunkUpdate",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/seibel/distanthorizons/core/util/threading/PriorityTaskPicker$Executor;execute(Ljava/lang/Runnable;)V"))
  private void cruising$submittedProgress(
      PriorityTaskPicker.Executor executor, Runnable task, Operation<Void> original) {
    original.call(executor, task); // Rejection stays with DH; it requeues the original update.
    if (Thread.currentThread() == cruising$processingThread) cruising$madeProgress = true;
  }

  @WrapOperation(
      method = "runQueueingLoop",
      at = @At(value = "INVOKE", target = "Ljava/lang/Object;wait()V"))
  private void cruising$recheckBeforeEmptyWait(Object notifier, Operation<Void> original)
      throws InterruptedException {
    // DH already holds this monitor. Work arriving between its earlier empty check and
    // acquiring the monitor must not be stranded after the producer's notification.
    if (!cruising$enabled() || updateQueue.isEmpty() && preUpdateQueue.isEmpty())
      original.call(notifier);
  }
}
