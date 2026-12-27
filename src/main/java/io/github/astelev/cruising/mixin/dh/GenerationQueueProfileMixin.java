package io.github.astelev.cruising.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.generation.tasks.DataSourceRetrievalTask;
import io.github.astelev.cruising.compat.dh.profile.GenerationDiagnostics;
import io.github.astelev.cruising.compat.dh.profile.GenerationProfile;
import io.github.astelev.cruising.compat.dh.profile.QueuedGenerationTask;
import java.util.concurrent.CompletableFuture;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
    targets = "com.seibel.distanthorizons.core.generation.queues.WorldGenerationQueue",
    remap = false)
public abstract class GenerationQueueProfileMixin {
  @Inject(method = "<init>", at = @At("RETURN"))
  private void cruising$observeQueue(CallbackInfo ci) {
    if (GenerationProfile.enabled()) GenerationDiagnostics.observeQueue(this);
  }

  @WrapMethod(method = "submitRetrievalTask")
  private java.util.concurrent.CompletableFuture<?> cruising$wait(
      long pos, byte detail, Operation<java.util.concurrent.CompletableFuture<?>> original) {
    long start = GenerationProfile.asyncStart();
    var future = original.call(pos, detail);
    if (start != 0 && future != null)
      future.whenComplete(
          (r, e) -> GenerationProfile.asyncEnd("async.request.detail_" + detail, start, e != null));
    return future;
  }

  @WrapMethod(method = "startGenerationEvent")
  private CompletableFuture<FullDataSourceV2> cruising$dispatch(
      DataSourceRetrievalTask task, Operation<CompletableFuture<FullDataSourceV2>> original) {
    if (!GenerationProfile.enabled()) return original.call(task);
    if ((Object) task instanceof QueuedGenerationTask tracked)
      GenerationProfile.queueWait(tracked.cruising$queuedAt());
    long start = GenerationProfile.asyncStart(),
        id = GenerationProfile.active("dispatch.detail_" + task.requestDetailLevel);
    try {
      var future = original.call(task);
      future.whenComplete(
          (result, error) -> {
            GenerationProfile.inactive(id);
            GenerationProfile.asyncEnd(
                "async.dispatched.detail_" + task.requestDetailLevel, start, error != null);
          });
      return future;
    } catch (RuntimeException | Error e) {
      GenerationProfile.inactive(id);
      GenerationProfile.asyncEnd("async.dispatched.detail_" + task.requestDetailLevel, start, true);
      throw e;
    }
  }
}
