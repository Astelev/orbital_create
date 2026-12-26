package io.github.astelev.cruising.mixin.dh;

import io.github.astelev.cruising.compat.dh.profile.GenerationDiagnostics;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
    targets =
        "com.seibel.distanthorizons.common.wrappers.worldGeneration.roughSurface.height.DhRoughSurfaceHeightFinder_neoforge",
    remap = false)
public abstract class GenerationHeightFinderProfileMixin {
  @Shadow @Final public boolean usingCavelessDensity;

  @Inject(method = "<init>", at = @At("RETURN"))
  private void cruising$heightMode(CallbackInfo ci) {
    GenerationDiagnostics.describe(
        "roughHeightFinder.usingCavelessDensity=" + usingCavelessDensity);
  }
}
