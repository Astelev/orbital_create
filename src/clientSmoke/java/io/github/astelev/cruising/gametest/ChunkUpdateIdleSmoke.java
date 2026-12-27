package io.github.astelev.cruising.gametest;

import com.google.common.cache.Cache;
import com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper_neoforge;
import com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper_neoforge;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.api.internal.chunkUpdating.*;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.level.IDhLevel;
import com.seibel.distanthorizons.core.pos.DhChunkPos;
import com.seibel.distanthorizons.core.util.threading.*;
import com.seibel.distanthorizons.core.wrapperInterfaces.chunk.IChunkWrapper;
import io.github.astelev.cruising.CruisingSpeed;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig;
import io.github.astelev.cruising.compat.dh.updates.ChunkUpdateLoopMetrics;
import java.lang.management.ManagementFactory;
import java.lang.reflect.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;

/**
 * Real transformed DH manager/executors; artificial blocked inputs never reach terrain processing.
 */
@net.neoforged.fml.common.EventBusSubscriber(
    modid = "cruising",
    value = net.neoforged.api.distmarker.Dist.CLIENT)
public final class ChunkUpdateIdleSmoke {
  private static boolean ran;
  private static volatile Throwable failure;
  private static int ticks;

  @SubscribeEvent
  public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event)
      throws Exception {
    if (!Boolean.getBoolean("cruising.chunkUpdateIdleSmoke")) return;
    if (failure != null) throw new AssertionError("Chunk update smoke failed", failure);
    if (ran) return;
    var mc = Minecraft.getInstance();
    mc.options.pauseOnLostFocus = false;
    if (mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen)
      for (var w : mc.screen.children())
        if (w instanceof net.minecraft.client.gui.components.Button b
            && b.getMessage().getString().contains("I know")) {
          b.onPress();
          return;
        }
    if (++ticks > 4000) throw new AssertionError("Idle queue smoke timed out");
    if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || ticks < 100)
      return;
    var realLevel =
        SharedApi.getAbstractDhWorld()
            .getLevel(
                ServerLevelWrapper_neoforge.getWrapper(mc.getSingleplayerServer().overworld()));
    if (!(realLevel instanceof com.seibel.distanthorizons.core.level.DhClientServerLevel level)
        || level.clientside.ClientRenderStateRef.get() == null
        || ThreadPoolUtil.getChunkToLodBuilderExecutor() == null) return;
    ran = true;
    Thread runner =
        new Thread(
            () -> {
              try {
                runChecks(mc, level);
                mc.execute(mc::stop);
              } catch (Throwable error) {
                failure = error;
              }
            },
            "Cruising Idle Queue Smoke");
    runner.setDaemon(true);
    runner.start();
  }

  private static void runChecks(Minecraft mc, IDhLevel level) throws Exception {
    boolean saved = ProgressiveConfig.CHUNK_UPDATE_IDLE_WAIT.getAsBoolean();
    try {
      var off = sampleDeferred(false, level);
      var on = sampleDeferred(true, level);
      require(off.passes > on.passes * 20, "Idle polling did not fall: " + off + " -> " + on);
      require(on.passes < 200, "Optimized idle worker kept polling too quickly: " + on);
      if (off.cpuNanos > 20_000_000 && on.cpuNanos >= 0)
        require(
            on.cpuNanos < off.cpuNanos * .25 + 5_000_000,
            "Idle CPU did not fall: " + off + " -> " + on);
      CruisingSpeed.LOGGER.info("CRUISING_IDLE_AB disabled={} enabled={}", off, on);
      ProgressiveConfig.CHUNK_UPDATE_IDLE_WAIT.set(true);
      verifyMissedNotification(level);
      verifyBackpressureAndRejection(level);
      verifyNativeUpdate(mc, level);
      CruisingSpeed.LOGGER.info(
          "CRUISING_CHUNK_UPDATE_IDLE_PASS: real DH no-progress CPU/polling comparison; debounce"
              + " preserved; producer wake after empty-check; unavailable/full/rejected executor;"
              + " no dropped update; real height/light/hash/LOD update and prompt shutdown");
    } finally {
      ProgressiveConfig.CHUNK_UPDATE_IDLE_WAIT.set(saved);
    }
  }

  private record Sample(long passes, long waits, long cpuNanos, double wallMs) {}

  private static Sample sampleDeferred(boolean enabled, IDhLevel level) throws Exception {
    ProgressiveConfig.CHUNK_UPDATE_IDLE_WAIT.set(enabled);
    var manager = new ChunkUpdateQueueManager("cruising-idle-ab-" + enabled);
    var metrics = metrics(manager);
    try {
      await(
          () ->
              metrics.cruising$updateThread() != null
                  && metrics.cruising$updateThread().getState() == Thread.State.WAITING,
          "initial native empty wait");
      manager.addItemToUpdateQueue(new DhChunkPos(0, 0), deferred(level));
      await(() -> metrics.cruising$updatePasses() > 3, "worker to observe blocked update");
      var cpu = ManagementFactory.getThreadMXBean();
      long id = metrics.cruising$updateThread().threadId();
      long beforeCpu = cpu.getThreadCpuTime(id),
          before = System.nanoTime(),
          passes = metrics.cruising$updatePasses(),
          waits = metrics.cruising$updateWaits();
      TimeUnit.MILLISECONDS.sleep(600);
      long afterCpu = cpu.getThreadCpuTime(id);
      require(manager.getQueuedCount() == 1, "Debounce consumed a future-dated update");
      return new Sample(
          metrics.cruising$updatePasses() - passes,
          metrics.cruising$updateWaits() - waits,
          beforeCpu < 0 || afterCpu < 0 ? -1 : afterCpu - beforeCpu,
          (System.nanoTime() - before) / 1e6);
    } finally {
      closeAndJoin(manager);
    }
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void verifyMissedNotification(IDhLevel level) throws Exception {
    var manager = new ChunkUpdateQueueManager("cruising-missed-notification");
    var metrics = metrics(manager);
    var entered = new CountDownLatch(1);
    var produced = new CountDownLatch(1);
    var armed = new AtomicBoolean(true);
    Field cacheField = ChunkUpdateQueueManager.class.getField("queuedChunkWrapperByChunkPos");
    cacheField.setAccessible(true);
    Object cache = cacheField.get(manager);
    try {
      await(
          () ->
              metrics.cruising$updateThread() != null
                  && metrics.cruising$updateThread().getState() == Thread.State.WAITING,
          "initial empty wait");
      Object proxy =
          Proxy.newProxyInstance(
              Cache.class.getClassLoader(),
              new Class[] {Cache.class},
              (p, m, a) -> {
                if (m.getName().equals("cleanUp") && armed.compareAndSet(true, false)) {
                  entered.countDown();
                  if (!produced.await(5, TimeUnit.SECONDS))
                    throw new AssertionError("Producer did not arrive");
                }
                try {
                  return m.invoke(cache, a);
                } catch (InvocationTargetException e) {
                  throw e.getCause();
                }
              });
      cacheField.set(manager, proxy);
      Object monitor = notifier(manager);
      synchronized (monitor) {
        monitor.notifyAll();
      }
      require(entered.await(5, TimeUnit.SECONDS), "Worker did not enter the empty-check race");
      // Deliberately notify before the native worker reaches its original Object.wait.
      long passes = metrics.cruising$updatePasses();
      manager.addItemToUpdateQueue(new DhChunkPos(0, 0), deferred(level));
      produced.countDown();
      await(
          () -> metrics.cruising$updatePasses() > passes + 2 && metrics.cruising$updateWaits() > 0,
          "work after the early notification");
      require(manager.getQueuedCount() == 1, "Race test lost its pending update");
      CruisingSpeed.LOGGER.info(
          "CRUISING_IDLE_NOTIFY_PASS native empty-check/notification race rechecked under"
              + " notifier");
    } finally {
      produced.countDown();
      try {
        cacheField.set(manager, cache);
      } finally {
        closeAndJoin(manager);
      }
    }
  }

  private static void verifyBackpressureAndRejection(IDhLevel level) throws Exception {
    Field pool = ThreadPoolUtil.class.getDeclaredField("chunkToLodBuilderThreadPool");
    pool.setAccessible(true);
    Object saved = pool.get(null);
    Field parentField = PriorityTaskPicker.Executor.class.getDeclaredField("parentTaskPicker");
    parentField.setAccessible(true);
    var parent = (PriorityTaskPicker) parentField.get(saved);
    // These controlled executors are not registered with the parent's normal task list.
    // The full queue cannot drain, and no second global task-picker scheduler is created.
    var full = new PriorityTaskPicker.Executor(parent, "Cruising Test Full", 0, () -> false);
    var rejected = new PriorityTaskPicker.Executor(parent, "Cruising Test Rejected", 0, null);
    rejected.shutdownNow();
    for (int i = 0; i < full.getPoolSize() * 8 + 1; i++) full.execute(() -> {});
    try {
      for (Object replacement : new Object[] {null, full, rejected}) {
        pool.set(null, replacement);
        var manager = new ChunkUpdateQueueManager("cruising-backpressure");
        var metrics = metrics(manager);
        try {
          await(
              () ->
                  metrics.cruising$updateThread() != null
                      && metrics.cruising$updateThread().getState() == Thread.State.WAITING,
              "initial empty wait");
          var data = deferred(level);
          setQueuedAt(data, System.nanoTime() - TimeUnit.SECONDS.toNanos(1));
          manager.addItemToUpdateQueue(new DhChunkPos(0, 0), data);
          await(() -> metrics.cruising$updateWaits() > 1, "blocked executor wait");
          long passes = metrics.cruising$updatePasses();
          TimeUnit.MILLISECONDS.sleep(120);
          require(manager.getQueuedCount() == 1, "Blocked/rejected executor dropped the update");
          require(
              metrics.cruising$updatePasses() - passes < 60,
              "Blocked/rejected executor kept spinning");
          require(
              metrics.cruising$updateWorkPasses() == 0,
              "Rejected dispatch was counted as productive");
        } finally {
          closeAndJoin(manager);
        }
      }
      CruisingSpeed.LOGGER.info(
          "CRUISING_IDLE_BACKPRESSURE_PASS null/full/rejected native executors; update remains"
              + " queued and worker stops promptly");
    } finally {
      pool.set(null, saved);
      full.clearQueue();
      full.shutdownNow();
      rejected.shutdownNow();
    }
  }

  private static void verifyNativeUpdate(Minecraft mc, IDhLevel level) throws Exception {
    var server = mc.getSingleplayerServer();
    var wrapper =
        server
            .submit(
                () -> {
                  var chunk = server.overworld().getChunk(0, 0);
                  return new ChunkWrapper_neoforge(
                      chunk, ServerLevelWrapper_neoforge.getWrapper(server.overworld()));
                })
            .get(20, TimeUnit.SECONDS);
    var completed = new CompletableFuture<Void>();
    var dispatchedAt = new AtomicLong();
    IDhLevel delegate =
        (IDhLevel)
            Proxy.newProxyInstance(
                IDhLevel.class.getClassLoader(),
                new Class[] {IDhLevel.class},
                (p, m, a) -> {
                  try {
                    boolean updating = m.getName().equals("updateChunkAsync");
                    if (updating) dispatchedAt.set(System.nanoTime());
                    Object result = m.invoke(level, a);
                    if (updating) completed.complete(null);
                    return result;
                  } catch (InvocationTargetException e) {
                    throw e.getCause();
                  }
                });
    Field outputPool = ThreadPoolUtil.class.getDeclaredField("chunkToLodBuilderThreadPool");
    outputPool.setAccessible(true);
    Object savedPool = outputPool.get(null);
    var outputPicker = new PriorityTaskPicker();
    var nativeOutput = outputPicker.createExecutor("Cruising Test Native Output");
    outputPool.set(null, nativeOutput);
    var manager = new ChunkUpdateQueueManager("cruising-real-native-update");
    var metrics = metrics(manager);
    boolean saved = Config.Common.LodBuilding.disableUnchangedChunkCheck.get();
    try {
      Config.Common.LodBuilding.disableUnchangedChunkCheck.set(true);
      var data = new ChunkUpdateData(wrapper, delegate);
      manager.addItemToPreUpdateQueue(wrapper.getChunkPos(), data);
      try {
        completed.get(10, TimeUnit.SECONDS);
      } catch (TimeoutException timeout) {
        Thread t = metrics.cruising$updateThread();
        var ex = ThreadPoolUtil.getChunkToLodBuilderExecutor();
        CruisingSpeed.LOGGER.error(
            "CRUISING_IDLE_NATIVE_TIMEOUT queued={} passes={} work={} waits={} thread={} stack={}"
                + " executorQueued={} running={} canRun={}",
            manager.getQueuedCount(),
            metrics.cruising$updatePasses(),
            metrics.cruising$updateWorkPasses(),
            metrics.cruising$updateWaits(),
            t == null ? null : t.getState(),
            t == null ? null : java.util.Arrays.toString(t.getStackTrace()),
            ex == null ? -1 : ex.getQueueSize(),
            ex == null ? -1 : ex.getRunningTaskCount(),
            ex == null ? null : ex.canRun());
        for (var e : Thread.getAllStackTraces().entrySet())
          if (e.getKey().getName().startsWith("DH-LOD Builder"))
            CruisingSpeed.LOGGER.error(
                "CRUISING_IDLE_BUILDER_STACK {} {}",
                e.getKey().getName(),
                java.util.Arrays.toString(e.getValue()));
        throw timeout;
      }
      await(() -> !manager.contains(wrapper.getChunkPos()), "native update completion");
      require(
          dispatchedAt.get() - data.firstQueuedNanoTime
              >= ChunkUpdateQueueManager.UPDATE_DEBOUNCE_NANOS,
          "Native debounce was bypassed");
      require(
          metrics.cruising$updateWorkPasses() >= 1,
          "Native preprocess/dispatch paths did not progress");
      CruisingSpeed.LOGGER.info(
          "CRUISING_IDLE_NATIVE_UPDATE_PASS real chunk heightmaps, block lighting and LOD update"
              + " completed after {}ms; waits={} workPasses={}",
          (dispatchedAt.get() - data.firstQueuedNanoTime) / 1e6,
          metrics.cruising$updateWaits(),
          metrics.cruising$updateWorkPasses());
    } finally {
      Config.Common.LodBuilding.disableUnchangedChunkCheck.set(saved);
      try {
        closeAndJoin(manager);
      } finally {
        outputPool.set(null, savedPool);
        try {
          await(
              () -> nativeOutput.getQueueSize() == 0 && nativeOutput.getRunningTaskCount() == 0,
              "isolated native executor drain");
        } finally {
          outputPicker.shutdownNow();
        }
      }
    }
  }

  private static ChunkUpdateData deferred(IDhLevel level) throws Exception {
    IChunkWrapper stub =
        (IChunkWrapper)
            Proxy.newProxyInstance(
                IChunkWrapper.class.getClassLoader(),
                new Class[] {IChunkWrapper.class},
                (p, m, a) -> {
                  if (m.getName().equals("getChunkPos")) return new DhChunkPos(0, 0);
                  if (m.getName().equals("toString")) return "deferred idle fixture";
                  throw new AssertionError("Unready update unexpectedly processed: " + m.getName());
                });
    var data = new ChunkUpdateData(stub, level);
    setQueuedAt(data, System.nanoTime() + TimeUnit.MINUTES.toNanos(10));
    return data;
  }

  private static void setQueuedAt(ChunkUpdateData data, long time) throws Exception {
    var f = ChunkUpdateData.class.getField("firstQueuedNanoTime");
    f.setAccessible(true);
    f.setLong(data, time);
  }

  private static Object notifier(ChunkUpdateQueueManager manager) throws Exception {
    var f = ChunkUpdateQueueManager.class.getDeclaredField("queueThreadNotifier");
    f.setAccessible(true);
    return f.get(manager);
  }

  private static ChunkUpdateLoopMetrics metrics(ChunkUpdateQueueManager manager) {
    return (ChunkUpdateLoopMetrics) (Object) manager;
  }

  private static void closeAndJoin(ChunkUpdateQueueManager manager) throws Exception {
    Thread worker = metrics(manager).cruising$updateThread();
    manager.close();
    if (worker != null) {
      worker.join(3000);
      require(!worker.isAlive(), "DH queue worker did not stop after shutdown interrupt");
    }
  }

  private static void await(BooleanSupplier condition, String what) throws Exception {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > end) throw new AssertionError("Timed out waiting for " + what);
      TimeUnit.MILLISECONDS.sleep(2);
    }
  }

  private static void require(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }
}
