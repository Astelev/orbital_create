package io.github.astelev.cruising.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator;
import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.generation.DhWorldGenerator;
import com.seibel.distanthorizons.core.generation.tasks.DataSourceRetrievalTask;
import com.seibel.distanthorizons.core.level.IDhServerLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveWorldBounds;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveDiagnostics;
import io.github.astelev.cruising.compat.dh.progressive.*;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;

@Pseudo
@Mixin(targets="com.seibel.distanthorizons.core.generation.queues.WorldGenerationQueue",remap=false)
public abstract class ProgressiveQueueMixin implements ProgressiveQueueAccess {
    @Shadow @Final private IDhApiWorldGenerator generator;
    @Shadow @Final private IDhServerLevel level;
    @Shadow private DhBlockPos2D generationTargetPos;
    @Shadow @Final private ConcurrentHashMap<Long,DataSourceRetrievalTask> waitingTaskByPos;
    @Shadow @Final private java.util.concurrent.ExecutorService queueingThread;
    @Unique private final java.util.Set<Long> cruising$coveragePositions=ConcurrentHashMap.newKeySet();
    @Override public void cruising$markPreview(long pos,boolean needed){if(needed)cruising$coveragePositions.add(pos);else cruising$coveragePositions.remove(pos);}
    @Override public void cruising$previewExecute(Runnable task){queueingThread.execute(task);}
    @Override public Focus cruising$previewFocus(){var p=generationTargetPos;int radius=Integer.MAX_VALUE;
        if(level instanceof com.seibel.distanthorizons.core.level.DhClientServerLevel combined){var state=combined.clientside.ClientRenderStateRef.get();if(state==null)return null;radius=state.viewDiameterInBlocks/2;}
        return p==null?null:new Focus(p.x,p.z,cruising$width(),radius);}
    @Override public int cruising$previewWaiting(){int floor=Math.min(ProgressivePriority.initialDetail(ProgressiveConfig.INITIAL_DETAIL.getAsInt(),cruising$width()),io.github.astelev.cruising.compat.dh.DhFlightState.minimumDetail());
        if(floor==0)return waitingTaskByPos.size();int n=0;for(var task:waitingTaskByPos.values())if(DhSectionPos.getDetailLevel(task.pos)-6>=floor)n++;return n;}

    @Override public boolean cruising$previewSupported(){return generator instanceof DhWorldGenerator builtin && builtin.roughGenerator!=null && Config.Common.WorldGenerator.generatorPlan.get().surfaceGenEnabled;}
    @Override public int cruising$flightDetail() {
        int detail = io.github.astelev.cruising.compat.dh.DhFlightState.minimumDetail();
        if (detail == 0 || !ProgressiveConfig.flightCoverage() || !cruising$previewSupported()
                || !(level instanceof com.seibel.distanthorizons.core.level.DhClientServerLevel combined)
                || combined.clientside == null) return 0;
        var state = combined.clientside.ClientRenderStateRef.get();
        if (state == null) return 0;
        // The root itself never renders. Avoid sections wider than the active tree or planet.
        int cap = Math.min(state.quadtree.treeRootDetailLevel - 7, generator.getLargestDataDetailLevel());
        return Math.max(0, Math.min(cap, ProgressivePriority.initialDetail(detail, cruising$width())));
    }
    @Unique private int cruising$width(){var mc=level.getServerLevelWrapper().getWrappedMcObject();if(mc instanceof Level world){return ProgressiveWorldBounds.width(world);}return 0;}
    @Override public boolean cruising$previewAllowed(long pos) {
        var mc=level.getServerLevelWrapper().getWrappedMcObject();
        if(mc instanceof Level world){return ProgressiveWorldBounds.inside(world,pos);}
        return false;
    }
    @Override public boolean cruising$previewNear(long pos,int radius) {
        var p=generationTargetPos;return p==null || ProgressivePriority.sectionDistance(DhSectionPos.getCenterBlockPosX(pos),DhSectionPos.getCenterBlockPosZ(pos),p.x,p.z,cruising$width(),DhSectionPos.getBlockWidth(pos))<=radius;
    }
    @WrapOperation(method="tryStartNextWorldGenTask",at=@At(value="INVOKE",target="Ljava/util/concurrent/ConcurrentHashMap;reduceEntries(JLjava/util/function/Function;Ljava/util/function/BiFunction;)Ljava/lang/Object;"))
    private Object cruising$coarseFirst(ConcurrentHashMap<Long,DataSourceRetrievalTask> map,long threshold,Function<Map.Entry<Long,DataSourceRetrievalTask>,Object> transform,
            BiFunction<Object,Object,Object> reduce,Operation<Object> original,@Local(argsOnly=true) DhBlockPos2D target) {
        int preferred = cruising$flightDetail();
        if (preferred > 0) {
            // Snapshot once for parallel reductions. Every task remains eligible, including detail 0.
            Function<Map.Entry<Long,DataSourceRetrievalTask>,Object> coverage = entry -> {
                Object result = transform.apply(entry);
                if (result instanceof ProgressiveTaskRank pair) {
                    int detail = DhSectionPos.getDetailLevel(entry.getKey()) - 6;
                    pair.cruising$rank(ProgressivePriority.score(pair.cruising$rank(), detail, preferred, true));
                }
                return result;
            };
            return original.call(map, threshold, coverage, reduce);
        }
        if(!ProgressiveConfig.enabled() || !cruising$previewSupported())return original.call(map,threshold,transform,reduce);
        int initial=ProgressiveConfig.INITIAL_DETAIL.getAsInt(),radius=ProgressiveConfig.RADIUS.getAsInt(),width=cruising$width();
        int generationFloor=Math.min(ProgressivePriority.initialDetail(initial,width),io.github.astelev.cruising.compat.dh.DhFlightState.minimumDetail());
        Function<Map.Entry<Long,DataSourceRetrievalTask>,Object> ranked=entry->{
            int queuedDetail=DhSectionPos.getDetailLevel(entry.getKey())-6;
            if(queuedDetail<generationFloor)return null;
            Object result=transform.apply(entry);if(result instanceof ProgressiveTaskRank pair) {
                long pos=entry.getKey();int detail=DhSectionPos.getDetailLevel(pos)-6;
                boolean near=cruising$coveragePositions.contains(pos) || ProgressivePriority.sectionDistance(DhSectionPos.getCenterBlockPosX(pos),DhSectionPos.getCenterBlockPosZ(pos),target.x,target.z,width,DhSectionPos.getBlockWidth(pos))<=radius;
                pair.cruising$rank(ProgressivePriority.score(pair.cruising$rank(),detail,initial,near));
            }return result;
        };
        ProgressiveDiagnostics.count("server","progressive.queue_rank");return original.call(map,threshold,ranked,reduce);
    }
}
