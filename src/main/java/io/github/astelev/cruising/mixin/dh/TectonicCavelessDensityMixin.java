package io.github.astelev.cruising.mixin.dh;

import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * DH 3.5 discovers paths ending in /sloped_cheese, overlooking tectonic:sloped_cheese. Supply that
 * registered function to its unchanged sampler construction and terrain validation.
 */
@Pseudo
@Mixin(
    targets =
        "com.seibel.distanthorizons.common.wrappers.worldGeneration.roughSurface.height.DhRoughSurfaceHeightFinder_neoforge",
    remap = false)
public abstract class TectonicCavelessDensityMixin {
  @Inject(method = "getRegisteredCavelessDensities", at = @At("RETURN"))
  private static void cruising$tectonicCandidate(
      RegistryAccess registries, CallbackInfoReturnable<Map<String, DensityFunction>> cir) {
    var key = ResourceLocation.fromNamespaceAndPath("tectonic", "sloped_cheese");
    registries
        .lookupOrThrow(Registries.DENSITY_FUNCTION)
        .listElements()
        .filter(holder -> holder.key().location().equals(key))
        .findFirst()
        .ifPresent(holder -> cir.getReturnValue().putIfAbsent(key.toString(), holder.value()));
  }
}
