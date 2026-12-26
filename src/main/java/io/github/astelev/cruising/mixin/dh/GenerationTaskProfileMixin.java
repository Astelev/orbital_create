package io.github.astelev.cruising.mixin.dh;

import io.github.astelev.cruising.compat.dh.profile.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
    targets = "com.seibel.distanthorizons.core.generation.tasks.DataSourceRetrievalTask",
    remap = false)
public abstract class GenerationTaskProfileMixin implements QueuedGenerationTask {
  @Unique private long cruising$queuedAt;

  @Inject(method = "<init>", at = @At("RETURN"))
  private void cruising$queued(CallbackInfo ci) {
    cruising$queuedAt = GenerationProfile.asyncStart();
  }

  @Override
  public long cruising$queuedAt() {
    return cruising$queuedAt;
  }
}
