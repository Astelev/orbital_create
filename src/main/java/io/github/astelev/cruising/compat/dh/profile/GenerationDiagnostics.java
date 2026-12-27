package io.github.astelev.cruising.compat.dh.profile;

import io.github.astelev.cruising.CruisingSpeed;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import jdk.jfr.Recording;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Bounded JFR + summaries. All file IO, reflection and periodic reporting use one daemon, not DH
 * workers.
 */
public final class GenerationDiagnostics {
  private static final boolean MARKER =
      GenerationDiagnostics.class.getResource("/cruising-generation-diagnostic") != null;
  private static final ScheduledExecutorService EXEC =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            var t = new Thread(r, "Cruising Generation Diagnostics");
            t.setDaemon(true);
            return t;
          });
  private static final AtomicBoolean REPORTER = new AtomicBoolean(), AUTO = new AtomicBoolean();
  private static volatile boolean manual;
  private static volatile Path reportPath;
  private static volatile Recording recording;
  private static volatile long completed;
  private static final Set<String> DESCRIPTIONS = ConcurrentHashMap.newKeySet();

  public static boolean capturing() {
    var r = recording;
    return r != null && r.getState() == jdk.jfr.RecordingState.RUNNING;
  }

  public static long completedCaptures() {
    return completed;
  }

  public static void describe(String text) {
    if (DESCRIPTIONS.size() < 64) DESCRIPTIONS.add(text);
  }

  private static Path jfrPath;
  private static ScheduledFuture<?> finish, reporter;
  private static long reportBytes, lastGcCount = -1, lastGcMs = -1;
  private static volatile boolean suspended;
  private static final java.util.concurrent.CopyOnWriteArrayList<
          java.lang.ref.WeakReference<Object>>
      QUEUES = new java.util.concurrent.CopyOnWriteArrayList<>();

  public static boolean suspended() {
    return suspended;
  }

  public static void worldOpened() {
    suspended = false;
  }

  public static void observeQueue(Object queue) {
    QUEUES.removeIf(ref -> ref.get() == null);
    if (QUEUES.size() < 32) QUEUES.add(new java.lang.ref.WeakReference<>(queue));
  }

  public static boolean forced() {
    return manual
        || Boolean.parseBoolean(
            System.getProperty("cruising.generationDiagnostics", Boolean.toString(MARKER)));
  }

  public static void ensureReporter() {
    if (suspended) return;
    if (REPORTER.compareAndSet(false, true))
      EXEC.execute(
          () ->
              reporter =
                  EXEC.scheduleAtFixedRate(() -> safeReport(false), 20, 20, TimeUnit.SECONDS));
    if (forced() && AUTO.compareAndSet(false, true)) start(120);
  }

  public static void start(int seconds) {
    int bounded = Math.max(10, Math.min(300, seconds));
    prepareCapture();
    EXEC.execute(() -> startCapture(bounded));
  }

  public static void startWatching(int x, int z) {
    prepareCapture();
    EXEC.execute(() -> {
      if (recording != null) finishCapture("starting region watch");
      manual = true;
      LodRenderWatch.set(new LodRenderWatch(x, z));
      startCapture(60);
    });
  }

  private static void prepareCapture() {
    suspended = false;
    manual = true;
    AUTO.set(true);
    ensureReporter();
  }

  public static void stop() {
    EXEC.execute(() -> finishCapture("requested"));
  }

  public static void report() {
    EXEC.execute(() -> safeReport(true));
  }

  public static void worldClosed() {
    suspended = true;
    EXEC.execute(
        () -> {
          if (recording != null || forced() || GenerationProfile.hasData())
            finishCapture("world closed");
          manual = false;
          AUTO.set(false);
          REPORTER.set(false);
          if (reporter != null) reporter.cancel(false);
          reporter = null;
          reportPath = null;
        });
  }

  private static void startCapture(int seconds) {
    if (recording != null) {
      CruisingSpeed.LOGGER.info("[CRUISING-GEN-DIAG] Capture already active: {}", jfrPath);
      return;
    }
    try {
      Path dir = FMLPaths.GAMEDIR.get().resolve("logs/cruising-diagnostics");
      Files.createDirectories(dir);
      String name =
          java.time.format.DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss")
                  .withZone(java.time.ZoneOffset.UTC)
                  .format(java.time.Instant.now())
              + "-"
              + UUID.randomUUID().toString().substring(0, 8);
      var watch = LodRenderWatch.active();
      if (watch != null) name += "-watch-x" + watch.x() + "-z" + watch.z();
      reportPath = dir.resolve(name + ".txt");
      jfrPath = dir.resolve(name + ".jfr");
      reportBytes = 0;
      append(
          List.of(
              "Cruising generation diagnostic / DH 3.5.0",
              "Capture "
                  + seconds
                  + "s; JFR limit 24 MiB; text limit 5 MiB. Parallel/nested timings overlap, async"
                  + " latency is not CPU cost.",
              "Java="
                  + System.getProperty("java.version")
                  + " VM="
                  + System.getProperty("java.vm.name")
                  + " OS="
                  + System.getProperty("os.name")
                  + " arch="
                  + System.getProperty("os.arch"),
              "processors="
                  + Runtime.getRuntime().availableProcessors()
                  + " maxHeapMiB="
                  + Runtime.getRuntime().maxMemory() / 1048576));
      var mods =
          ModList.get().getMods().stream()
              .map(m -> m.getModId() + "=" + m.getVersion())
              .sorted()
              .toList();
      append(
          List.of(
              "Loaded mods (presence is not evidence of conflict): " + String.join(", ", mods)));
      runtimeSnapshot();
      recording = new Recording();
      recording.setName("Cruising world generation");
      recording.setToDisk(true);
      recording.setDumpOnExit(true);
      recording.setMaxSize(24L * 1024 * 1024);
      recording.setMaxAge(Duration.ofSeconds(seconds + 5));
      recording.setDestination(jfrPath);
      recording.enable(LodRenderTransition.class);
      recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(20)).withStackTrace();
      recording.enable("jdk.NativeMethodSample").withPeriod(Duration.ofMillis(20)).withStackTrace();
      for (String event : List.of("jdk.ThreadPark", "jdk.JavaMonitorEnter", "jdk.JavaMonitorWait"))
        recording.enable(event).withThreshold(Duration.ofMillis(20)).withStackTrace();
      for (String event : List.of("jdk.FileRead", "jdk.FileWrite"))
        recording.enable(event).withThreshold(Duration.ofMillis(10)).withStackTrace();
      for (String event :
          List.of(
              "jdk.GarbageCollection",
              "jdk.GCPhasePause",
              "jdk.CPULoad",
              "jdk.ThreadCPULoad",
              "jdk.PhysicalMemory")) recording.enable(event);
      recording.start();
      if (watch != null) {
        var marker = new LodRenderTransition();
        marker.transition = "region watch started";
        marker.sectionX = watch.x();
        marker.sectionZ = watch.z();
        marker.watched = true;
        marker.commit();
        append(List.of("Watching X/Z " + watch.x() + ", " + watch.z() + " within ±" + LodRenderWatch.RADIUS + " blocks."));
      }
      finish = EXEC.schedule(() -> finishCapture("time limit"), seconds, TimeUnit.SECONDS);
      CruisingSpeed.LOGGER.info(
          "[CRUISING-GEN-DIAG] Started {}s capture. Output: {} and {}. Use /cruising_diagnostics"
              + " stop to finish early.",
          seconds,
          jfrPath,
          reportPath);
    } catch (Exception | LinkageError e) {
      if (recording != null) {
        recording.close();
        recording = null;
      }
      LodRenderWatch.set(null);
      CruisingSpeed.LOGGER.warn(
          "[CRUISING-GEN-DIAG] JFR unavailable; aggregate timings remain active", e);
      append(List.of("JFR unavailable: " + e.getClass().getName() + ": " + e.getMessage()));
    }
  }

  private static void finishCapture(String reason) {
    if (finish != null) finish.cancel(false);
    finish = null;
    safeReport(true);
    if (recording != null) {
      try {
        recording.stop();
        recording.close();
        completed++;
        CruisingSpeed.LOGGER.info(
            "[CRUISING-GEN-DIAG] Capture saved ({}): {} and {}", reason, jfrPath, reportPath);
      } catch (Exception e) {
        CruisingSpeed.LOGGER.warn("[CRUISING-GEN-DIAG] Could not finish capture", e);
      } finally {
        recording = null;
      }
    }
    manual = false;
    LodRenderWatch.set(null);
  }

  public static synchronized void append(List<String> lines) {
    Path p = reportPath;
    if (p == null || reportBytes >= 5L * 1024 * 1024) return;
    try {
      String text = String.join("\n", lines) + "\n";
      byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      Files.write(p, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      reportBytes += bytes.length;
    } catch (Exception e) {
      reportPath = null;
      CruisingSpeed.LOGGER.warn("[CRUISING-GEN-DIAG] Cannot write summary", e);
    }
  }

  private static void safeReport(boolean force) {
    try {
      if (GenerationProfile.enabled() || force) {
        GenerationProfile.report(force);
        runtimeSnapshot();
      }
    } catch (Exception | LinkageError e) {
      CruisingSpeed.LOGGER.warn("[CRUISING-GEN-DIAG] Snapshot unavailable", e);
    }
  }

  private static void runtimeSnapshot() {
    var lines = new ArrayList<String>();
    lines.add("[CRUISING-GEN-DIAG] flight.preferredDetail="
        + io.github.astelev.cruising.compat.dh.DhFlightState.minimumDetail()
        + " bypassMotionPause=" + io.github.astelev.cruising.compat.dh.DhFlightState.bypassMotionPause()
        + " gate=" + io.github.astelev.cruising.compat.dh.DhFlightState.recentGate());
    lines.add(
        "[CRUISING-GEN-DIAG] cruising.dhChunkUpdates.avoidIdlePolling="
            + (!io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig.SPEC.isLoaded()
                || io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig
                    .CHUNK_UPDATE_IDLE_WAIT
                    .getAsBoolean()));
    DESCRIPTIONS.stream().sorted().forEach(d -> lines.add("[CRUISING-GEN-DIAG] " + d));
    var rt = Runtime.getRuntime();
    long count = 0, time = 0;
    for (var gc : ManagementFactory.getGarbageCollectorMXBeans()) {
      if (gc.getCollectionCount() > 0) count += gc.getCollectionCount();
      if (gc.getCollectionTime() > 0) time += gc.getCollectionTime();
    }
    lines.add(
        "[CRUISING-GEN-DIAG] heapUsedMiB="
            + (rt.totalMemory() - rt.freeMemory()) / 1048576
            + " heapMaxMiB="
            + rt.maxMemory() / 1048576
            + " gcCountDelta="
            + (lastGcCount < 0 ? 0 : count - lastGcCount)
            + " gcMsDelta="
            + (lastGcMs < 0 ? 0 : time - lastGcMs)
            + " liveThreads="
            + ManagementFactory.getThreadMXBean().getThreadCount());
    lastGcCount = count;
    lastGcMs = time;
    if (ModList.get().isLoaded("distanthorizons"))
      try {
        var pools = Class.forName("com.seibel.distanthorizons.core.util.threading.ThreadPoolUtil");
        for (String name :
            List.of(
                "getWorldGenExecutor",
                "getFileHandlerExecutor",
                "getRenderLoadingExecutor",
                "getUpdatePropagatorExecutor",
                "getChunkToLodBuilderExecutor")) {
          Object pool = pools.getMethod(name).invoke(null);
          if (pool == null) continue;
          Class<?> c = pool.getClass();
          lines.add(
              "[CRUISING-GEN-DIAG] "
                  + name
                  + " queued="
                  + c.getMethod("getQueueSize").invoke(pool)
                  + " running="
                  + c.getMethod("getRunningTaskCount").invoke(pool)
                  + " pool="
                  + c.getMethod("getPoolSize").invoke(pool)
                  + " canRun="
                  + c.getMethod("canRun").invoke(pool));
        }
        for (String path :
            List.of(
                "Common$WorldGenerator.generatorPlan",
                "Common$WorldGenerator.chunkGeneratorMode",
                "Common$WorldGenerator.limitIfServerUnhealthy",
                "Common$WorldGenerator.pauseIfMovingQuickly",
                "Common$MultiThreading.numberOfThreads",
                "Common$MultiThreading.threadRunTimeRatio")) {
          int dot = path.indexOf('.');
          try {
            Object entry =
                Class.forName(
                        "com.seibel.distanthorizons.core.config.Config$" + path.substring(0, dot))
                    .getField(path.substring(dot + 1))
                    .get(null);
            lines.add(
                "[CRUISING-GEN-DIAG] dh."
                    + path
                    + "="
                    + entry.getClass().getMethod("get").invoke(entry));
          } catch (ReflectiveOperationException ignored) {
          }
        }
      } catch (ReflectiveOperationException | LinkageError e) {
        lines.add("[CRUISING-GEN-DIAG] DH snapshot unavailable: " + e.getClass().getSimpleName());
      }
    for (var ref : QUEUES) {
      Object queue = ref.get();
      if (queue == null) continue;
      try {
        Class<?> type = queue.getClass();
        var field = type.getDeclaredField("generator");
        field.setAccessible(true);
        Object generator = field.get(queue);
        lines.add(
            "[CRUISING-GEN-DIAG] nativeQueue="
                + Integer.toHexString(System.identityHashCode(queue))
                + " generator="
                + generator.getClass().getName()
                + " waiting="
                + type.getMethod("getWaitingTaskCount").invoke(queue)
                + " inProgress="
                + type.getMethod("getInProgressTaskCount").invoke(queue)
                + " estimatedChunks="
                + type.getMethod("getRetrievalEstimatedRemainingChunkCount").invoke(queue));
      } catch (ReflectiveOperationException e) {
        lines.add(
            "[CRUISING-GEN-DIAG] native queue snapshot unavailable: "
                + e.getClass().getSimpleName());
      }
    }
    var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
    if (server != null) {
      lines.add(
          "[CRUISING-GEN-DIAG] enabledDataPacks=" + server.getPackRepository().getSelectedIds());
    }
    if (server != null)
      for (var level : server.getAllLevels()) {
        var generator = level.getChunkSource().getGenerator();
        lines.add(
            "[CRUISING-GEN-DIAG] dimension="
                + level.dimension().location()
                + " generator="
                + generator.getClass().getName()
                + " biomeSource="
                + generator.getBiomeSource().getClass().getName());
        if (generator instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator noise)
          lines.add("[CRUISING-GEN-DIAG] noiseSettings=" + noise.generatorSettings().unwrapKey());
      }
    lines.forEach(CruisingSpeed.LOGGER::info);
    append(lines);
  }

  private GenerationDiagnostics() {}
}
