package io.github.astelev.cruising.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider;
import com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection;
import com.seibel.distanthorizons.core.render.QuadTree.QuadTreeTickNodeHolder;
import com.seibel.distanthorizons.core.level.IDhClientLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.util.objects.quadTree.QuadNode;
import io.github.astelev.cruising.compat.dh.DhFlightConfig;
import io.github.astelev.cruising.compat.dh.DhFlightState;
import io.github.astelev.cruising.compat.dh.DhLodCoverage;
import io.github.astelev.cruising.compat.dh.progressive.FlightSurfaceRequests;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveQueueAccess;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import io.github.astelev.cruising.compat.dh.DhGenerationPriority;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree", remap = false)
public abstract class LodQuadTreeMixin {
    @Shadow @Final private FullDataSourceProviderV2 fullDataSourceProvider;
    @Shadow @Final private Set<Long> queuedGenerationPosSet;
    @Shadow @Final private QuadTreeTickNodeHolder tickNodeHolder;
    @Shadow @Final private IDhClientLevel level;
    @Shadow private byte minRootRenderDetailLevel;
    @Shadow public abstract byte calcExpectedDetailLevel(DhBlockPos2D camera, long pos);
    @Shadow private void recursivelyDisableChildNodes(QuadNode<LodRenderSection> node) {
        throw new AssertionError();
    }

    @Unique private final FlightSurfaceRequests cruising$surfaces = new FlightSurfaceRequests();
    @Unique private final ArrayList<QuadNode<LodRenderSection>> cruising$previousCoverage = new ArrayList<>();
    @Unique private final Set<LodRenderSection> cruising$prefetch = new HashSet<>();

    @Inject(method = "onDetailLevelTooLow", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/render/QuadTree/QuadTreeTickNodeHolder;addDisableNode(Lcom/seibel/distanthorizons/core/util/objects/quadTree/QuadNode;)V",
            ordinal = 1), cancellable = true)
    private void cruising$keepSampledParent(DhBlockPos2D camera, QuadNode<LodRenderSection> root,
            QuadNode<LodRenderSection> node, boolean coveredByBiggerNode, CallbackInfoReturnable<Boolean> cir) {
        if (!DhFlightConfig.ENABLED.getAsBoolean() || !DhFlightConfig.MODIFY_DH.getAsBoolean()
                || coveredByBiggerNode || node.value == null) return;
        var buffer = node.value.renderBufferContainer;
        if (DhLodCoverage.samples(buffer) != DhLodCoverage.Samples.GENERATED
                || !buffer.buffersUploaded || buffer.vboBufferCount() == 0) return;
        try {
            for (int i = 0; i < 4; i++) {
                if (!cruising$collectInherited(node.getChildByIndex(i))) return;
            }
            if (fullDataSourceProvider.getGeneratorPlan().generationEnabled) {
                for (var child : cruising$previousCoverage) tickNodeHolder.addHiddenWorldGenNode(child);
            }
            tickNodeHolder.addEnableNode(node);
            recursivelyDisableChildNodes(node);
            cir.setReturnValue(true);
        } finally {
            cruising$previousCoverage.clear();
        }
    }

    @Unique
    private boolean cruising$collectInherited(QuadNode<LodRenderSection> node) {
        if (node == null || cruising$previousCoverage.size() >= 64) return false;
        if (tickNodeHolder.getEnabledNodes().contains(node)
                || tickNodeHolder.getEnableDeleteChildrenNodes().contains(node)) {
            if (node.value == null || DhLodCoverage.samples(node.value.renderBufferContainer)
                    != DhLodCoverage.Samples.INHERITED) return false;
            cruising$previousCoverage.add(node);
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (!cruising$collectInherited(node.getChildByIndex(i))) return false;
        }
        return true;
    }

    @Inject(method = "loadQueuedSections", at = @At("HEAD"))
    private void cruising$prepareFinerMeshes(DhBlockPos2D camera, HashSet<LodRenderSection> loading, CallbackInfo ci) {
        cruising$prefetch.clear();
        var heading = DhFlightState.travelMotion();
        if (!DhFlightState.bypassMotionPause() || !heading.moving()
                || com.seibel.distanthorizons.core.render.CameraZoom.INSTANCE.magnification > 1) return;

        var ahead = new DhBlockPos2D(camera.x + (int)Math.round(256 * heading.x()),
                camera.z + (int)Math.round(256 * heading.z()));
        var desired = tickNodeHolder.getEnableDeleteChildrenNodes();
        var candidates = new ArrayList<QuadNode<LodRenderSection>>();
        for (var node : desired) {
            long pos = node.sectionPos;
            int detail = DhSectionPos.getDetailLevel(pos) - 6;
            if (detail > 0 && Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(ahead, pos)) < detail
                    && ahead.dist(DhSectionPos.getCenterBlockPosX(pos), DhSectionPos.getCenterBlockPosZ(pos))
                    < camera.dist(DhSectionPos.getCenterBlockPosX(pos), DhSectionPos.getCenterBlockPosZ(pos))) {
                candidates.add(node);
            }
        }
        candidates.sort(Comparator.comparingInt(node -> DhSectionPos.getManhattanBlockDistance(node.sectionPos, camera)));
        for (int i = 0; i < Math.min(8, candidates.size()); i++) {
            var node = candidates.get(i);
            // Keep the existing render choice and its native generation request.
            desired.remove(node);
            tickNodeHolder.getEnabledNodes().add(node);
            tickNodeHolder.addHiddenWorldGenNode(node);
            recursivelyDisableChildNodes(node);
            for (int childIndex = 0; childIndex < 4; childIndex++) {
                long pos = DhSectionPos.getChildByIndex(node.sectionPos, childIndex);
                if (!((LodQuadTree)(Object)this).isSectionPosInBounds(pos)) continue;
                var child = node.getChildByIndex(childIndex);
                var section = child == null ? null : child.value;
                if (section == null) {
                    section = new LodRenderSection(pos, (LodQuadTree)(Object)this, level, fullDataSourceProvider);
                    node.setValue(pos, section);
                }
                if (!section.gpuUploadComplete() && !section.gpuUploadInProgress() && loading.add(section)) {
                    cruising$prefetch.add(section);
                }
            }
        }
    }

    @WrapOperation(method = "loadQueuedSections", at = @At(value = "INVOKE",
            target = "Ljava/util/ArrayList;sort(Ljava/util/Comparator;)V"))
    private void cruising$loadVisibleFirst(ArrayList<LodRenderSection> sections, Comparator<LodRenderSection> distance,
            Operation<Void> original) {
        if (!cruising$prefetch.isEmpty()) {
            distance = Comparator.comparing((LodRenderSection section) -> cruising$prefetch.contains(section))
                    .thenComparing(distance);
        }
        original.call(sections, distance);
    }

    @Inject(method = "onDetailLevelTooLow", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/render/QuadTree/LodRenderSection;canRender()Z"),
            cancellable = true)
    private void cruising$keepVisibleCoverage(DhBlockPos2D playerPos, QuadNode<LodRenderSection> root,
            QuadNode<LodRenderSection> node, boolean coveredByBiggerNode, CallbackInfoReturnable<Boolean> cir) {
        if (!DhFlightConfig.ENABLED.getAsBoolean() || !DhFlightConfig.MODIFY_DH.getAsBoolean()
                || node.value.getRenderingEnabled() || coveredByBiggerNode) return;

        // The preferred subdivision is incomplete. Keep the last visible partition
        // only if all four quadrants still have coverage in this tree.
        try {
            for (int i = 0; i < 4; i++) {
                if (!cruising$collectVisible(node.getChildByIndex(i))) return;
            }
            recursivelyDisableChildNodes(node);
            tickNodeHolder.addDisableNode(node);
            for (var retained : cruising$previousCoverage) {
                tickNodeHolder.getDisableNodes().remove(retained);
                tickNodeHolder.getEnabledNodes().add(retained);
            }
            cir.setReturnValue(true);
        } finally {
            cruising$previousCoverage.clear();
        }
    }

    @Unique
    private boolean cruising$collectVisible(QuadNode<LodRenderSection> node) {
        if (node == null || !((LodQuadTree)(Object)this).isSectionPosInBounds(node.sectionPos)
                || cruising$previousCoverage.size() >= 64)
            return false;
        if (node.value != null && node.value.getRenderingEnabled() && node.value.canRender()) {
            cruising$previousCoverage.add(node);
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (!cruising$collectVisible(node.getChildByIndex(i))) return false;
        }
        return true;
    }

    @WrapOperation(method = "startQueuedRetrievalTasks", at = @At(value = "INVOKE",
            target = "Ljava/util/ArrayList;sort(Ljava/util/Comparator;)V"))
    private void cruising$preferFlightSurfaces(ArrayList<Long> positions, Comparator<Long> distance,
            Operation<Void> original) {
        if (com.seibel.distanthorizons.core.render.CameraZoom.INSTANCE.magnification <= 1
                && fullDataSourceProvider instanceof GeneratedFullDataSourceProvider provider
                && provider.worldGenQueueRef.get() instanceof ProgressiveQueueAccess queue) {
            int detail = queue.cruising$flightDetail();
            if (detail > 0) {
                distance = cruising$surfaces.prioritize((LodQuadTree)(Object)this, provider, queue,
                        detail, positions, queuedGenerationPosSet, distance);
            }
        }
        original.call(positions, distance);
    }

    @Inject(method = {"loadQueuedSections", "startQueuedRetrievalTasks"}, at = @At("HEAD"))
    private void cruising$snapshotTravel(CallbackInfo ci) {
        DhGenerationPriority.beginSort(com.seibel.distanthorizons.core.render.CameraZoom.INSTANCE.magnification <= 1);
    }

    @Inject(method = {"loadQueuedSections", "startQueuedRetrievalTasks"}, at = @At("RETURN"))
    private void cruising$finishTravelSort(CallbackInfo ci) {
        DhGenerationPriority.endSort();
    }

    @Inject(method = "startQueuedRetrievalTasks", at = @At("RETURN"))
    private void cruising$rememberAcceptedSurfaces(CallbackInfo ci) {
        cruising$surfaces.afterAdmission(queuedGenerationPosSet);
    }

    @Inject(method = "lambda$startQueuedRetrievalTasks$0", at = @At("RETURN"), cancellable = true)
    private static void cruising$forwardData(@Coerce Object target, Long a, Long b,
            CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(DhGenerationPriority.compare(cir.getReturnValue(), target, a, b));
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="lambda$loadQueuedSections$0",
        at=@At(value="INVOKE",target="Lcom/seibel/distanthorizons/core/pos/DhSectionPos;getChebyshevSignedBlockDistance(JLcom/seibel/distanthorizons/core/pos/blockPos/DhBlockPos2D;)I"))
    private int cruising$meshParentDistance(long pos, com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D target,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> original) {
        return DhGenerationPriority.meshDistance(original.call(pos,target),pos,target);
    }
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="lambda$loadQueuedSections$0",
        at=@At(value="INVOKE",target="Lcom/seibel/distanthorizons/core/pos/blockPos/DhBlockPos2D;dist(II)D"))
    private double cruising$meshCenterDistance(com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D target,int x,int z,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Double> original) {
        return DhGenerationPriority.meshDistance(original.call(target,x,z),x,z,target);
    }
}
