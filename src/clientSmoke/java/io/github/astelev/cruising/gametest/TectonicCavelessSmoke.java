package io.github.astelev.cruising.gametest;

import com.seibel.distanthorizons.common.wrappers.worldGeneration.roughSurface.height.DhRoughSurfaceDensitySampler_neoforge;
import com.seibel.distanthorizons.common.wrappers.worldGeneration.roughSurface.height.DhRoughSurfaceHeightFinder_neoforge;
import io.github.astelev.cruising.CruisingSpeed;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.*;
import net.neoforged.bus.api.SubscribeEvent;

/** Real registries, Tectonic functions and DH samplers. Not packaged in the mod. */
@net.neoforged.fml.common.EventBusSubscriber(
    modid = "cruising",
    value = net.neoforged.api.distmarker.Dist.CLIENT)
public final class TectonicCavelessSmoke {
  private static boolean ran;
  private static volatile Throwable failure;

  @SubscribeEvent
  public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
    if (!Boolean.getBoolean("cruising.tectonicCavelessSmoke")) return;
    if (failure != null) throw new AssertionError("Caveless smoke failed", failure);
    var mc = Minecraft.getInstance();
    mc.options.pauseOnLostFocus = false;
    if (mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen)
      for (var widget : mc.screen.children())
        if (widget instanceof net.minecraft.client.gui.components.Button button
            && button.getMessage().getString().contains("I know")) {
          button.onPress();
          return;
        }
    if (ran || mc.player == null || mc.getSingleplayerServer() == null) return;
    ran = true;
    new Thread(
            () -> {
              try {
                check(mc.getSingleplayerServer().overworld());
                mc.execute(mc::stop);
              } catch (Throwable error) {
                CruisingSpeed.LOGGER.error("CRUISING_TECTONIC_FAIL", error);
                failure = error;
              }
            },
            "Cruising Tectonic Smoke")
        .start();
  }

  @SuppressWarnings("unchecked")
  private static void check(ServerLevel level) throws Exception {
    var type = DhRoughSurfaceHeightFinder_neoforge.class;
    var registered =
        type.getDeclaredMethod(
            "getRegisteredCavelessDensities", net.minecraft.core.RegistryAccess.class);
    registered.setAccessible(true);
    var candidates = (Map<String, DensityFunction>) registered.invoke(null, level.registryAccess());
    var key = ResourceLocation.parse("tectonic:sloped_cheese");
    boolean tectonic =
        level
            .registryAccess()
            .lookupOrThrow(Registries.DENSITY_FUNCTION)
            .get(net.minecraft.resources.ResourceKey.create(Registries.DENSITY_FUNCTION, key))
            .isPresent();
    if (net.neoforged.fml.ModList.get().isLoaded("tectonic") && !tectonic)
      throw new AssertionError("Tectonic fixture must enable its world-generation pack");
    if (tectonic != candidates.containsKey(key.toString()))
      throw new AssertionError("Candidate registration mismatch: " + candidates.keySet());
    var generator = (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
    var settings = generator.generatorSettings().value();
    var nativeFinder =
        new DhRoughSurfaceHeightFinder_neoforge(
            level,
            level.getChunkSource().randomState(),
            level.getMinBuildHeight(),
            level.getMaxBuildHeight());
    if (!nativeFinder.usingCavelessDensity)
      throw new AssertionError(
          "Native DH validation rejected " + (tectonic ? "Tectonic" : "vanilla"));
    if (!tectonic) {
      CruisingSpeed.LOGGER.info(
          "CRUISING_CAVELESS_VANILLA_PASS: no Tectonic candidate; native fast mode preserved");
      return;
    }
    var candidate = candidates.get(key.toString());
    var sample =
        type.getDeclaredMethod(
            "findYAboveSurface",
            DhRoughSurfaceDensitySampler_neoforge.class,
            boolean.class,
            int.class,
            int.class);
    sample.setAccessible(true);
    for (long seed : new long[] {level.getSeed(), 1L, -987654321L}) {
      var noises = level.registryAccess().lookupOrThrow(Registries.NOISE);
      var fullState = RandomState.create(settings, noises, seed);
      var router = settings.noiseRouter();
      var fastRouter =
          new NoiseRouter(
              router.barrierNoise(),
              router.fluidLevelFloodednessNoise(),
              router.fluidLevelSpreadNoise(),
              router.lavaNoise(),
              router.temperature(),
              router.vegetation(),
              router.continents(),
              router.erosion(),
              router.depth(),
              router.ridges(),
              router.initialDensityWithoutJaggedness(),
              candidate,
              router.veinToggle(),
              router.veinRidged(),
              router.veinGap());
      var fastSettings =
          new NoiseGeneratorSettings(
              settings.noiseSettings(),
              settings.defaultBlock(),
              settings.defaultFluid(),
              fastRouter,
              settings.surfaceRule(),
              settings.spawnTarget(),
              settings.seaLevel(),
              settings.disableMobGeneration(),
              settings.aquifersEnabled(),
              settings.oreVeinsEnabled(),
              settings.useLegacyRandomSource());
      var fastState = RandomState.create(fastSettings, noises, seed);
      var full =
          new DhRoughSurfaceDensitySampler_neoforge(fullState, fullState.router().finalDensity());
      var fast =
          new DhRoughSurfaceDensitySampler_neoforge(fastState, fastState.router().finalDensity());
      full.createThreadLocal();
      fast.createThreadLocal();
      try {
        var rng = new Random(61792);
        int n = 1088, bad = 0, max = 0, high = 0;
        long fullNanos = 0, fastNanos = 0;
        for (int i = 0; i < n; i++) {
          int x = i < 64 ? (i / 8 - 4) * 1024 : rng.nextInt(131072) - 65536;
          int z = i < 64 ? (i % 8 - 4) * 1024 : rng.nextInt(131072) - 65536;
          long before = System.nanoTime();
          int a = height(sample, nativeFinder, full, false, x, z);
          fullNanos += System.nanoTime() - before;
          before = System.nanoTime();
          int b = height(sample, nativeFinder, fast, true, x, z);
          fastNanos += System.nanoTime() - before;
          int delta = Math.abs(a - b);
          max = Math.max(max, delta);
          if (delta > 8) bad++;
          high = Math.max(high, a);
        }
        CruisingSpeed.LOGGER.info(
            "CRUISING_TECTONIC_SAMPLE seed={} columns={} deviatingOver8={} maxDeviation={}"
                + " highest={} fullMs={} fastMs={}",
            seed,
            n,
            bad,
            max,
            high,
            fullNanos / 1e6,
            fastNanos / 1e6);
        if (bad > n * .2)
          throw new AssertionError("Broad validation exceeded native 20% tolerance");
      } finally {
        full.removeThreadLocal();
        fast.removeThreadLocal();
      }
    }
    CruisingSpeed.LOGGER.info(
        "CRUISING_TECTONIC_CAVELESS_PASS: native validation retained; 3264 comparison columns"
            + " across 3 seeds");
  }

  private static int height(
      Method method, Object finder, Object sampler, boolean fast, int x, int z) throws Exception {
    return (Integer) method.invoke(finder, sampler, fast, x, z);
  }
}
