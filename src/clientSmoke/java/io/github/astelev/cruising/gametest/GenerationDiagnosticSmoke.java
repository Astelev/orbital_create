package io.github.astelev.cruising.gametest;

import com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper_neoforge;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.generation.DhWorldGenerator;
import com.seibel.distanthorizons.core.level.IDhServerLevel;
import io.github.astelev.cruising.CruisingSpeed;
import io.github.astelev.cruising.compat.dh.profile.*;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig;
import java.nio.file.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;

@net.neoforged.fml.common.EventBusSubscriber(
    modid = "cruising",
    value = net.neoforged.api.distmarker.Dist.CLIENT)
public final class GenerationDiagnosticSmoke {
  private static int ticks, phase;
  private static long completed;

  @SubscribeEvent
  public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)
      throws Exception {
    if (!Boolean.getBoolean("cruising.generationProfileSmoke")) return;
    var mc = Minecraft.getInstance();
    mc.options.pauseOnLostFocus = false;
    if (mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen)
      for (var w : mc.screen.children())
        if (w instanceof net.minecraft.client.gui.components.Button b
            && b.getMessage().getString().contains("I know")) {
          b.onPress();
          return;
        }
    if (++ticks > 4000) throw new AssertionError("Diagnostic smoke timeout phase=" + phase);
    if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || ticks < 100)
      return;
    var server = mc.getSingleplayerServer();
    if (phase == 0) {
      if (!(server.overworld().getChunkSource().getGenerator()
          instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator))
        throw new AssertionError("Expected real noise world");
      if (ProgressiveConfig.PROFILE.getAsBoolean())
        throw new AssertionError("Fixture must have saved profile=false");
      if (!GenerationProfile.enabled())
        throw new AssertionError("Diagnostic artifact did not override saved false");
      if (ProgressiveConfig.enabled())
        throw new AssertionError("Diagnostics activated legacy scheduler");
      var task =
          new com.seibel.distanthorizons.core.generation.tasks.DataSourceRetrievalTask(6, (byte) 0);
      if (!((Object) task instanceof QueuedGenerationTask tracked)
          || tracked.cruising$queuedAt() == 0)
        throw new AssertionError("Queue timestamp mixin missing");
      var level =
          SharedApi.getAbstractDhWorld()
              .getLevel(ServerLevelWrapper_neoforge.getWrapper(server.overworld()));
      if (!(level instanceof IDhServerLevel)) return;
      completed = GenerationDiagnostics.completedCaptures();
      GenerationDiagnostics.start(20);
      phase = 1;
      return;
    }
    if (phase == 1 && GenerationDiagnostics.capturing()) {
      var level =
          (IDhServerLevel)
              SharedApi.getAbstractDhWorld()
                  .getLevel(ServerLevelWrapper_neoforge.getWrapper(server.overworld()));
      var generator = new DhWorldGenerator(level);
      var executor = Executors.newSingleThreadExecutor();
      var saved = Config.Common.WorldGenerator.generatorPlan.get();
      var generate =
          Dh350ClientSmoke.class.getDeclaredMethod(
              "generate",
              DhWorldGenerator.class,
              ExecutorService.class,
              int.class,
              int.class,
              int.class);
      generate.setAccessible(true);
      try {
        Config.Common.WorldGenerator.generatorPlan.set(
            com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiGeneratorPlan.SURFACE_ONLY);
        generate.invoke(null, generator, executor, 2, 94, 137);
        generate.invoke(null, generator, executor, 0, 94, 137);
      } finally {
        executor.shutdownNow();
        Config.Common.WorldGenerator.generatorPlan.set(saved);
      }
      for (String key :
          java.util.List.of(
              "dh.rough_surface.detail_0",
              "rough.detail_0.height",
              "rough.detail_0.biome",
              "rough.detail_0.material",
              "rough.detail_0.features",
              "rough.detail_2.structures"))
        if (!GenerationProfile.observed(key))
          throw new AssertionError("Missing detailed timing: " + key);
      GenerationDiagnostics.stop();
      phase = 2;
      return;
    }
    if (phase == 2 && GenerationDiagnostics.completedCaptures() > completed) {
      var dir = mc.gameDirectory.toPath().resolve("logs/cruising-diagnostics");
      Path jfr;
      try (var files = Files.list(dir)) {
        jfr =
            files
                .filter(p -> p.toString().endsWith(".jfr"))
                .max(java.util.Comparator.comparing(Path::toString))
                .orElseThrow();
      }
      long samples = 0;
      try (var reader = new jdk.jfr.consumer.RecordingFile(jfr)) {
        while (reader.hasMoreEvents()) {
          var e = reader.readEvent();
          if (e.getEventType().getName().equals("jdk.ExecutionSample")) samples++;
        }
      }
      if (samples == 0) throw new AssertionError("JFR missing CPU stack samples");
      String summary = Files.readString(Path.of(jfr.toString().replace(".jfr", ".txt")));
      if (!summary.contains("rough.detail_0.height")
          || !summary.contains("NoiseBasedChunkGenerator")
          || !summary.contains("getWorldGenExecutor"))
        throw new AssertionError("Summary missing phases/world/pool snapshot");
      CruisingSpeed.LOGGER.info(
          "CRUISING_DIAGNOSTIC_PASS real noise surface at detail 2/0 complete; batched"
              + " height/biome/material/structures/features timings; queue timestamp; native"
              + " scheduling unchanged; saved profile=false overridden only by diagnostic marker;"
              + " readable JFR with {} CPU samples; bounded summary written",
          samples);
      phase = 3;
      mc.stop();
    }
  }
}
