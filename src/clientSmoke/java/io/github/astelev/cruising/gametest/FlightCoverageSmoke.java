package io.github.astelev.cruising.gametest;

import com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider;
import com.seibel.distanthorizons.core.generation.DhWorldGenerator;
import com.seibel.distanthorizons.core.generation.queues.WorldGenerationQueue;
import com.seibel.distanthorizons.core.level.DhClientServerLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection;
import com.seibel.distanthorizons.core.render.QuadTree.QuadTreeTickNodeHolder;
import com.seibel.distanthorizons.core.util.objects.quadTree.QuadNode;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.api.enums.config.EDhApiWorldCompressionMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import io.github.astelev.cruising.CruisingSpeed;
import io.github.astelev.cruising.compat.dh.DhFlightState;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveQueueAccess;
import java.nio.file.Files;
import java.util.Set;

/** Drive the transformed DH retrieval worker and reduction separately from the live world's queue. */
final class FlightCoverageSmoke {
    static void run(DhClientServerLevel level) throws Exception {
        verifyGeneratedColumns();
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
            var tree = new LodQuadTree(level, 4096, 0, 0, provider) {
                @Override public byte calcExpectedDetailLevel(DhBlockPos2D target, long pos) {
                    return target.x >= 128 ? (byte)0 : 1;
                }
            };
            try {
                verifyVisibleCoverage(level, provider, tree);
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

    private static void verifyVisibleCoverage(DhClientServerLevel level,
            GeneratedFullDataSourceProvider provider, LodQuadTree tree) throws Exception {
        long parentPos = DhSectionPos.encode((byte)8, 0, 0);
        var root = new QuadNode<LodRenderSection>(DhSectionPos.getParentPos(parentPos), (byte)6);
        var sections = new java.util.ArrayList<LodRenderSection>();
        try {
            var parent = new LodRenderSection(parentPos, tree, level, provider) {
                @Override public boolean canRender() { return true; }
            };
            root.setValue(parentPos, parent);
            sections.add(parent);
            for (int i = 0; i < 4; i++) {
                long child = DhSectionPos.getChildByIndex(parentPos, i);
                for (int j = 0; j < 4; j++) {
                    long pos = DhSectionPos.getChildByIndex(child, j);
                    var visible = new LodRenderSection(pos, tree, level, provider) {
                        @Override public boolean canRender() { return true; }
                    };
                    visible.setRenderingEnabled(true);
                    root.setValue(pos, visible);
                    sections.add(visible);
                }
            }
            var node = root.getNode(parentPos);
            // This isolated tree is driven directly, before tick() initializes its view limits.
            var detailLimit = LodQuadTree.class.getDeclaredField("minRootRenderDetailLevel");
            detailLimit.setAccessible(true);
            detailLimit.setByte(tree, (byte)1);
            var field = LodQuadTree.class.getDeclaredField("tickNodeHolder");
            field.setAccessible(true);
            var holder = (QuadTreeTickNodeHolder)field.get(tree);
            var select = LodQuadTree.class.getDeclaredMethod("onDetailLevelTooLow",
                    DhBlockPos2D.class, QuadNode.class, QuadNode.class, boolean.class);
            select.setAccessible(true);
            var camera = new DhBlockPos2D(0, 0);
            select.invoke(tree, camera, root, node, false);
            require(holder.getEnabledNodes().size() == 16 && !holder.getEnabledNodes().contains(node),
                    "Expected 16 retained sections, got " + holder.getEnabledNodes().size()
                            + " enabled and " + holder.getEnableDeleteChildrenNodes().size() + " selected leaves");
            require(holder.getEnabledNodes().stream().noneMatch(holder.getDisableNodes()::contains),
                    "Retained terrain was also marked for removal");

            holder.clear();
            sections.getLast().setRenderingEnabled(false);
            select.invoke(tree, camera, root, node, false);
            require(holder.getEnabledNodes().equals(Set.of(node)),
                    "Incomplete previous coverage prevented the coarse fallback");
            CruisingSpeed.LOGGER.info("DH350_FLIGHT_RENDER PASS keeps complete visible terrain during fallback");

            var prefetch = java.util.Arrays.stream(LodQuadTree.class.getDeclaredMethods())
                    .filter(method -> method.getName().endsWith("$cruising$prepareFinerMeshes"))
                    .findFirst().orElseThrow();
            prefetch.setAccessible(true);
            holder.clear();
            holder.addEnableDeleteChildrenNode(node);
            DhFlightState.publish(true, 0);
            DhFlightState.travelVelocity(60, 0);
            var approaching = new DhBlockPos2D(-64, 0);
            prefetch.invoke(tree, approaching, holder.getLoadSections(), null);
            require(holder.getEnabledNodes().equals(Set.of(node))
                    && holder.getEnableDeleteChildrenNodes().isEmpty()
                    && holder.getLoadSections().size() == 4,
                    "Flight lookahead did not load four children while preserving the visible parent");

            holder.clear();
            holder.addEnableDeleteChildrenNode(node);
            DhFlightState.travelVelocity(-60, 0);
            prefetch.invoke(tree, approaching, holder.getLoadSections(), null);
            require(holder.getEnableDeleteChildrenNodes().equals(java.util.List.of(node))
                    && holder.getLoadSections().isEmpty(), "Receding terrain was prefetched");
            DhFlightState.publish(false, 0);
            CruisingSpeed.LOGGER.info("DH350_FLIGHT_PREFETCH PASS only approaching children are queued before subdivision");

            var generated = io.github.astelev.cruising.compat.dh.DhLodCoverage.Samples.GENERATED;
            var inherited = io.github.astelev.cruising.compat.dh.DhLodCoverage.Samples.INHERITED;
            attachTestBuffer(parent, generated);
            for (int i = 0; i < 4; i++) {
                var child = node.getChildByIndex(i).value;
                sections.add(child);
                attachTestBuffer(child, inherited);
            }
            holder.clear();
            select.invoke(tree, camera, root, node, false);
            require(holder.getEnabledNodes().equals(Set.of(node)) && holder.getEnableDeleteChildrenNodes().isEmpty(),
                    "Inherited children displaced a mesh with generated samples");
            io.github.astelev.cruising.compat.dh.DhLodCoverage.attachSamples(
                    node.getChildByIndex(0).value.renderBufferContainer, generated);
            holder.clear();
            select.invoke(tree, camera, root, node, false);
            require(holder.getEnableDeleteChildrenNodes().size() == 4 && !holder.getEnabledNodes().contains(node),
                    "The parent blocked finer terrain with independent samples");
            CruisingSpeed.LOGGER.info("DH350_FLIGHT_SAMPLE_ORIGIN PASS distinguishes inherited and generated samples");
        } finally {
            sections.forEach(LodRenderSection::close);
        }
    }

    private static void attachTestBuffer(LodRenderSection section,
            io.github.astelev.cruising.compat.dh.DhLodCoverage.Samples samples) throws Exception {
        var type = com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding.LodBufferContainer.class;
        var ctor = type.getDeclaredConstructor(long.class, com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos.class,
                com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainVertexFormat.class);
        ctor.setAccessible(true);
        var buffer = ctor.newInstance(section.pos, new com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos(0, 0, 0),
                com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainVertexFormat.INDEXED_POS_TEXTURE_SIZE_COLORS_OFFSET_BLOCK_MATERIAL_META);
        var wrappers = type.getDeclaredField("vboOpaqueWrappers");
        wrappers.setAccessible(true);
        var wrapper = com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper.class;
        var dummy = java.lang.reflect.Proxy.newProxyInstance(wrapper.getClassLoader(),
                new Class<?>[]{wrapper}, (instance, method, args) -> null);
        var uploaded = java.lang.reflect.Array.newInstance(wrapper, 1);
        java.lang.reflect.Array.set(uploaded, 0, dummy);
        wrappers.set(buffer, uploaded);
        buffer.buffersUploaded = true;
        section.renderBufferContainer = buffer;
        io.github.astelev.cruising.compat.dh.DhLodCoverage.attachSamples(buffer, samples);
    }

    private static void verifyGeneratedColumns() {
        long parentPos = DhSectionPos.encode((byte)7, 0, 0);
        try (var parent = FullDataSourceV2.createEmpty(parentPos);
             var child = FullDataSourceV2.createEmpty(DhSectionPos.getChildByIndex(parentPos, 0))) {
            long coarseData = 1L << com.seibel.distanthorizons.core.util.FullDataPointUtil.HEIGHT_OFFSET;
            parent.getColumnAtRelPos(0, 0).add(coarseData);
            var detailed = new it.unimi.dsi.fastutil.longs.LongArrayList(new long[]{0});
            child.setSingleColumn(detailed, 0, 0, EDhApiWorldGenerationStep.FEATURES,
                    EDhApiWorldCompressionMode.VISUALLY_EQUAL);
            child.getColumnAtRelPos(0, 1).add(coarseData * 2);
            int solid = FullDataSourceV2.relativePosToIndex(0, 1);
            child.columnGenerationSteps.set(solid, EDhApiWorldGenerationStep.SURFACE.value);

            require(child.downsampleFromOneAboveDetailLevel(parent, new int[]{0}), "Missing columns were not filled");
            require(child.columnGenerationSteps.getByte(0) == EDhApiWorldGenerationStep.FEATURES.value
                    && child.columnWorldCompressionMode.getByte(0) == EDhApiWorldCompressionMode.VISUALLY_EQUAL.value
                    && child.getColumnAtRelPos(0, 0).getLong(0) == 0, "Generated air column was downgraded");
            require(child.columnGenerationSteps.getByte(solid) == EDhApiWorldGenerationStep.SURFACE.value
                    && child.getColumnAtRelPos(0, 1).getLong(0) == coarseData * 2, "Generated surface was downgraded");
            int missing = FullDataSourceV2.relativePosToIndex(1, 0);
            require(child.columnGenerationSteps.getByte(missing) == EDhApiWorldGenerationStep.DOWN_SAMPLED.value
                    && child.getColumnAtRelPos(1, 0).getLong(0) == coarseData, "Missing neighbor did not get coarse terrain");
            CruisingSpeed.LOGGER.info("DH350_FLIGHT_COLUMNS PASS preserve generated surface and air while filling holes");
        }
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
