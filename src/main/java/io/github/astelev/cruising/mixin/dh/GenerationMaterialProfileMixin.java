package io.github.astelev.cruising.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.astelev.cruising.compat.dh.profile.GenerationProfile;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(
    targets =
        "com.seibel.distanthorizons.common.wrappers.worldGeneration.roughSurface.blockFinder.DhRoughSurfaceBlockFinder$Request_neoforge",
    remap = false)
public abstract class GenerationMaterialProfileMixin {
  @WrapMethod(method = "calculateSurfaceBlock")
  private void cruising$material(
      Holder<Biome> biome,
      int x,
      int z,
      int surface,
      int water,
      int dx,
      int dz,
      Operation<Void> original) {
    long start = GenerationProfile.columnStart();
    try {
      original.call(biome, x, z, surface, water, dx, dz);
    } finally {
      GenerationProfile.columnEnd(GenerationProfile.ColumnPhase.MATERIAL, start);
    }
  }
}
