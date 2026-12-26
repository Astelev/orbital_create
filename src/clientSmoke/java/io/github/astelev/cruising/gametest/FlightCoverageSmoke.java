package io.github.astelev.cruising.gametest;

import com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider;
import com.seibel.distanthorizons.core.generation.DhWorldGenerator;
import com.seibel.distanthorizons.core.generation.queues.WorldGenerationQueue;
import com.seibel.distanthorizons.core.level.DhClientServerLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import io.github.astelev.cruising.CruisingSpeed;
import io.github.astelev.cruising.compat.dh.DhFlightState;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveQueueAccess;
import java.nio.file.Files;
import java.util.Set;

/** Drive the transformed DH retrieval worker and reduction separately from the live world's queue. */
final class FlightCoverageSmoke {
    static void run(DhClientServerLevel level) throws Exception {
        var directory = Files.createTempDirectory("cruising-flight-").toFile();
        var generator = new DhWorldGenerator(level) {
            boolean selecting;
            // Return a split after selection so this test never starts a real chunk task.
            @Override public byte getSmallestDataDetailLevel() { return selecting ? (byte)5 : 0; }
        };
        var queue = new WorldGenerationQueue(generator, level);
        try (var provider = new GeneratedFullDataSourceProvider(level, level.getSaveStructure(), directory) {
            int capacity = 1;
            @Override public boolean canQueueRetrievalNow() { return queue.getWaitingTaskCount() < capacity; }
        }) {
            provider.worldGenQueueRef.set(queue);
            var tree = new LodQuadTree(level, 4096, 0, 0, provider);
            try {
                var target = new DhBlockPos2D(0, 0);
                var field = LodQuadTree.class.getDeclaredField("missingGenerationPosSet");
                field.setAccessible(true);
                @SuppressWarnings("unchecked") var missing = (Set<Long>)field.get(tree);
                var admit = LodQuadTree.class.getDeclaredMethod("startQueuedRetrievalTasks", DhBlockPos2D.class);
                var choose = WorldGenerationQueue.class.getDeclaredMethod("tryStartNextWorldGenTask", DhBlockPos2D.class);
                admit.setAccessible(true);
                choose.setAccessible(true);
                long first = DhSectionPos.encode((byte)6, 0, 0);
                long second = DhSectionPos.encode((byte)6, 1, 0);
                missing.add(first);
                missing.add(second);
                DhFlightState.publish(true, 4);
                int detail = ((ProgressiveQueueAccess)queue).cruising$flightDetail();
                require(detail > 0 && detail <= 4, "Expected a supported flight detail, got " + detail);
                long surface = DhSectionPos.convertToDetailLevel(first, (byte)(6 + detail));
                long third = DhSectionPos.encode((byte)6, 1 << detail, 0);
                long nextSurface = DhSectionPos.convertToDetailLevel(third, (byte)(6 + detail));
                missing.add(third);
                admit.invoke(tree, target);
                require(queue.getWaitingTaskCount() == 1 && queue.requestPosExistsWhere(pos -> pos == surface)
                        && missing.size() == 3, "DH admission did not respect capacity");
                provider.capacity = 3;
                admit.invoke(tree, target);
                require(queue.getWaitingTaskCount() == 3 && queue.requestPosExistsWhere(pos -> pos == nextSurface)
                        && missing.equals(Set.of(second, third)), "A surface was lost when the queue filled");
                generator.selecting = true;
                choose.invoke(queue, target);
                choose.invoke(queue, target);
                require(queue.getWaitingTaskCount() == 1 && queue.requestPosExistsWhere(pos -> pos == first),
                        "A nearby refinement overtook the missing surface");
                require((Boolean)choose.invoke(queue, target) && queue.getWaitingTaskCount() == 0,
                        "Unused capacity did not start a refinement in flight");

                DhFlightState.publish(false, 0);
                generator.selecting = false;
                missing.clear();
                missing.add(first);
                missing.add(DhSectionPos.encode((byte)9, 2, 0));
                admit.invoke(tree, target);
                generator.selecting = true;
                choose.invoke(queue, target);
                require(queue.getWaitingTaskCount() == 1 && !queue.requestPosExistsWhere(pos -> pos == first),
                        "Ordinary DH distance priority did not resume");
                CruisingSpeed.LOGGER.info("DH350_FLIGHT_COVERAGE PASS shared surface, detail={}, spare capacity, native recovery", detail);
            } finally {
                DhFlightState.publish(false, 0);
                queue.removeRetrievalRequestIf(pos -> true);
                provider.worldGenQueueRef.set(null);
                tree.close();
            }
        } finally {
            queue.startClosingAsync(true, true).join();
        }
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
