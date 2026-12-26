package io.github.astelev.cruising.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.seibel.distanthorizons.common.wrappers.worldGeneration.roughSurface.objects.DhRoughBlockColumn_neoforge;
import com.seibel.distanthorizons.common.wrappers.worldGeneration.roughSurface.structures.DhRoughStructure_neoforge;
import com.seibel.distanthorizons.core.util.objects.posMap.Dh2DPosObjectMap;
import io.github.astelev.cruising.compat.dh.profile.GenerationProfile;
import io.github.astelev.cruising.compat.dh.profile.GenerationProfile.ColumnPhase;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Column timings use local accumulation, without a shared map, CPU-clock syscall or per-column log. */
@Pseudo
@Mixin(
    targets =
        "com.seibel.distanthorizons.common.wrappers.worldGeneration.DhRoughSurfaceGenerator_neoforge",
    remap = false)
public abstract class GenerationRoughPartsProfileMixin {
  @WrapMethod(method = "findYAboveSurface")
  private static int cruising$height(
      @Coerce Object params, int x, int z, Operation<Integer> original) {
    long start = GenerationProfile.columnStart();
    try {
      return original.call(params, x, z);
    } finally {
      GenerationProfile.columnEnd(ColumnPhase.HEIGHT, start);
    }
  }

  @WrapMethod(method = "getBiomeAtBlockPos")
  private static Holder<Biome> cruising$biome(
      @Coerce Object getter, int x, int y, int z, Operation<Holder<Biome>> original) {
    long start = GenerationProfile.columnStart();
    try {
      return original.call(getter, x, y, z);
    } finally {
      GenerationProfile.columnEnd(ColumnPhase.BIOME, start);
    }
  }

  @WrapMethod(method = "getStructures")
  private List<DhRoughStructure_neoforge> cruising$structures(
      int x, int z, int width, byte detail, Operation<List<DhRoughStructure_neoforge>> original) {
    long start = GenerationProfile.columnStart();
    try {
      return original.call(x, z, width, detail);
    } finally {
      GenerationProfile.columnEnd(ColumnPhase.STRUCTURES, start);
    }
  }

  @WrapMethod(method = "generateFeatures")
  private Dh2DPosObjectMap<DhRoughBlockColumn_neoforge> cruising$features(
      int x,
      int z,
      int width,
      byte detail,
      LongArrayList heights,
      @Coerce Object getter,
      List<DhRoughStructure_neoforge> structures,
      Operation<Dh2DPosObjectMap<DhRoughBlockColumn_neoforge>> original) {
    long start = GenerationProfile.columnStart();
    try {
      return original.call(x, z, width, detail, heights, getter, structures);
    } finally {
      GenerationProfile.columnEnd(ColumnPhase.FEATURES, start);
    }
  }

  @WrapMethod(method = "getCanopyBlockColumn")
  private DhRoughBlockColumn_neoforge cruising$canopy(
      Holder<Biome> biome,
      int x,
      int z,
      boolean underwater,
      Operation<DhRoughBlockColumn_neoforge> original) {
    long start = GenerationProfile.columnStart();
    try {
      return original.call(biome, x, z, underwater);
    } finally {
      GenerationProfile.columnEnd(ColumnPhase.CANOPY, start);
    }
  }
}
