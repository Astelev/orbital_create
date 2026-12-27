package io.github.astelev.cruising.mixin.dh;

import com.seibel.distanthorizons.core.level.IDhClientLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection;
import io.github.astelev.cruising.compat.dh.profile.LodRenderTransition;
import io.github.astelev.cruising.compat.dh.profile.LodRenderWatch;
import io.github.astelev.cruising.compat.dh.DhLodCoverage;
import java.util.ArrayList;
import java.util.HashMap;
import jdk.jfr.EventType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree", remap = false)
public abstract class LodRenderTraceMixin {
    @Shadow @Final private IDhClientLevel level;
    @Shadow private ArrayList<LodRenderSection> enabledSections;
    @Shadow private byte minRootRenderDetailLevel;
    @Shadow public abstract byte calcExpectedDetailLevel(DhBlockPos2D camera, long pos);

    @Unique private static final EventType cruising$event = EventType.getEventType(LodRenderTransition.class);
    @Unique private HashMap<Long, Integer> cruising$last = new HashMap<>();
    @Unique private HashMap<Long, Integer> cruising$current = new HashMap<>();
    @Unique private HashMap<Long, DhLodCoverage.Samples> cruising$lastSamples = new HashMap<>();
    @Unique private HashMap<Long, DhLodCoverage.Samples> cruising$currentSamples = new HashMap<>();
    @Unique private long cruising$lastCoarsening;
    @Unique private long cruising$lastBufferChange;
    @Unique private DhBlockPos2D cruising$previousCamera;
    @Unique private LodRenderWatch cruising$watch;

    @Inject(method = "updateAllRenderSections", at = @At("RETURN"))
    private void cruising$traceVisibleLods(DhBlockPos2D camera, CallbackInfo ci) {
        if (!cruising$event.isEnabled()) {
            cruising$last.clear();
            cruising$current.clear();
            cruising$lastSamples.clear();
            cruising$currentSamples.clear();
            cruising$watch = null;
            return;
        }
        cruising$current.clear();
        cruising$currentSamples.clear();
        int maxDetail = 6;
        for (var section : enabledSections) {
            var buffer = section.renderBufferContainer;
            if (buffer == null || !buffer.buffersUploaded || buffer.vboBufferCount() == 0) continue;
            cruising$current.put(section.pos, System.identityHashCode(buffer));
            cruising$currentSamples.put(section.pos, DhLodCoverage.samples(buffer));
            maxDetail = Math.max(maxDetail, DhSectionPos.getDetailLevel(section.pos));
        }
        var watch = LodRenderWatch.active();
        if (watch != null) cruising$traceRegion(watch, camera, maxDetail);
        cruising$watch = watch;
        long now = System.nanoTime();
        boolean logCoarsening = cruising$lastCoarsening == 0 || now - cruising$lastCoarsening >= 250_000_000L;
        boolean logBufferChange = cruising$lastBufferChange == 0 || now - cruising$lastBufferChange >= 250_000_000L;
        int coarsened = 0, replaced = 0;
        int nearestCoarsening = Integer.MAX_VALUE, nearestReplacement = Integer.MAX_VALUE;
        long oldSection = 0, coarseSection = 0, replacedSection = 0;
        for (var entry : cruising$last.entrySet()) {
            long pos = entry.getKey();
            Integer buffer = cruising$current.get(pos);
            if (buffer != null) {
                if (logBufferChange && !buffer.equals(entry.getValue())) {
                    replaced++;
                    int distance = DhSectionPos.getManhattanBlockDistance(pos, camera);
                    if (distance < nearestReplacement) {
                        nearestReplacement = distance;
                        replacedSection = pos;
                    }
                }
            } else {
                for (int detail = DhSectionPos.getDetailLevel(pos) + 1; detail <= maxDetail; detail++) {
                    long parent = DhSectionPos.convertToDetailLevel(pos, (byte)detail);
                    if (!cruising$current.containsKey(parent)) continue;
                    if (cruising$isApproaching(camera, pos)) {
                        if (watch == null || !cruising$inWatch(watch, pos)) {
                            int expected = Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(camera, parent));
                            cruising$record(detail - 6 > expected ? "coarse fallback while finer meshes are pending"
                                            : "coarse mesh selected at desired detail",
                                    camera, pos, parent, expected, 1, false, false);
                        }
                        break;
                    }
                    if (!logCoarsening) break;
                    coarsened++;
                    int distance = DhSectionPos.getManhattanBlockDistance(pos, camera);
                    if (distance < nearestCoarsening) {
                        nearestCoarsening = distance;
                        oldSection = pos;
                        coarseSection = parent;
                    }
                    break;
                }
            }
        }
        if (coarsened > 0) {
            cruising$lastCoarsening = now;
            int expected = Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(camera, coarseSection));
            String reason = DhSectionPos.getDetailLevel(coarseSection) - 6 > expected
                    ? "coarse fallback while finer meshes are pending" : "coarse mesh selected at desired detail";
            cruising$record(reason, camera, oldSection, coarseSection, expected, coarsened, false, false);
        }
        if (replaced > 0) {
            cruising$lastBufferChange = now;
            int expected = Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(camera, replacedSection));
            cruising$record("buffer replaced at same section size", camera, replacedSection, replacedSection,
                    expected, replaced, false, false);
        }
        var previous = cruising$last;
        cruising$last = cruising$current;
        cruising$current = previous;
        var previousSamples = cruising$lastSamples;
        cruising$lastSamples = cruising$currentSamples;
        cruising$currentSamples = previousSamples;
        cruising$previousCamera = camera;
    }

    @Unique
    private void cruising$traceRegion(LodRenderWatch watch, DhBlockPos2D camera, int maxDetail) {
        boolean initial = !watch.equals(cruising$watch);
        for (long pos : cruising$current.keySet()) {
            if (cruising$inWatch(watch, pos) && (initial || !cruising$last.containsKey(pos))) {
                int expected = Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(camera, pos));
                cruising$record(initial ? "initial visible mesh" : "mesh became visible", camera,
                        pos, pos, expected, 1, true, false);
            }
        }
        if (initial) return;
        for (var entry : cruising$last.entrySet()) {
            long pos = entry.getKey();
            if (!cruising$inWatch(watch, pos)) continue;
            Integer buffer = cruising$current.get(pos);
            if (buffer != null) {
                if (!buffer.equals(entry.getValue())) {
                    int expected = Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(camera, pos));
                    cruising$record("buffer replaced at same section size", camera,
                            pos, pos, expected, 1, true, false);
                }
                continue;
            }
            boolean coarseFound = false;
            for (int detail = DhSectionPos.getDetailLevel(pos) + 1; detail <= maxDetail; detail++) {
                long parent = DhSectionPos.convertToDetailLevel(pos, (byte)detail);
                if (!cruising$current.containsKey(parent)) continue;
                int expected = Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(camera, parent));
                cruising$record(detail - 6 > expected ? "coarse fallback while finer meshes are pending"
                                : "coarse mesh selected at desired detail",
                        camera, pos, parent, expected, 1, true, false);
                coarseFound = true;
                break;
            }
            if (coarseFound) continue;

            long area = 0, replacement = pos;
            int finer = 0;
            for (long child : cruising$current.keySet()) {
                if (DhSectionPos.getDetailLevel(child) >= DhSectionPos.getDetailLevel(pos)
                        || !DhSectionPos.contains(pos, child)) continue;
                long width = DhSectionPos.getBlockWidth(child);
                area += width * width;
                if (finer == 0 || DhSectionPos.getDetailLevel(child) > DhSectionPos.getDetailLevel(replacement))
                    replacement = child;
                finer++;
            }
            long width = DhSectionPos.getBlockWidth(pos);
            String change = area == width * width ? "replaced by finer meshes"
                    : finer > 0 ? "mesh lost with partial finer coverage" : "mesh lost without replacement";
            int expected = Math.min(minRootRenderDetailLevel, calcExpectedDetailLevel(camera, pos));
            cruising$record(change, camera, pos, replacement, expected, finer, true, finer == 0);
        }
    }

    @Unique
    private boolean cruising$inWatch(LodRenderWatch watch, long pos) {
        return watch.intersects(DhSectionPos.getMinCornerBlockX(pos), DhSectionPos.getMinCornerBlockZ(pos),
                DhSectionPos.getBlockWidth(pos));
    }

    @Unique
    private boolean cruising$isApproaching(DhBlockPos2D camera, long pos) {
        if (cruising$previousCamera == null) return false;
        int x = DhSectionPos.getCenterBlockPosX(pos);
        int z = DhSectionPos.getCenterBlockPosZ(pos);
        return camera.dist(x, z) < cruising$previousCamera.dist(x, z);
    }

    @Unique
    private void cruising$record(String transition, DhBlockPos2D camera, long oldPos,
            long newPos, int expected, int count, boolean watched, boolean missing) {
        var event = new LodRenderTransition();
        event.transition = transition;
        event.dimension = level.getLevelWrapper().getDimensionName();
        event.cameraX = camera.x;
        event.cameraZ = camera.z;
        event.approaching = cruising$isApproaching(camera, oldPos);
        event.sectionX = DhSectionPos.getMinCornerBlockX(oldPos);
        event.sectionZ = DhSectionPos.getMinCornerBlockZ(oldPos);
        event.replacementX = DhSectionPos.getMinCornerBlockX(newPos);
        event.replacementZ = DhSectionPos.getMinCornerBlockZ(newPos);
        event.watched = watched;
        event.oldCellBlocks = 1 << (DhSectionPos.getDetailLevel(oldPos) - 6);
        event.newCellBlocks = missing ? 0 : 1 << (DhSectionPos.getDetailLevel(newPos) - 6);
        event.expectedCellBlocks = 1 << Math.max(0, expected);
        event.affectedSections = count;
        event.oldSamples = cruising$lastSamples.getOrDefault(oldPos, DhLodCoverage.Samples.UNKNOWN).name();
        event.newSamples = cruising$currentSamples.getOrDefault(newPos, DhLodCoverage.Samples.UNKNOWN).name();
        event.commit();
    }
}
