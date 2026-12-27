package io.github.astelev.cruising.mixin.dh;

import io.github.astelev.cruising.compat.dh.DhLodCoverage;
import io.github.astelev.cruising.compat.dh.DhLodCoverageBridge;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.AbstractDhApiRenderDefinition;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.dataObjects.render.ColumnRenderSource;
import com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding.LodBufferContainer;
import com.seibel.distanthorizons.core.enums.EDhDirection;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

@Pseudo
@Mixin(targets="com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection",remap=false)
public abstract class LodCoverageMixin {
    @Unique private DhLodCoverage.Source cruising$coverage;
    @Unique private DhLodCoverage.Samples cruising$samples;
    @Inject(method="getAndBuildRenderData",at=@At("HEAD"))
    private void cruising$beginCoverage(CallbackInfoReturnable<Object> cir) {
        cruising$coverage = null;
        cruising$samples = DhLodCoverage.Samples.UNKNOWN;
    }
    @Inject(method="getRenderSourceForPos",at=@At("RETURN"))
    private void cruising$captureColumns(long pos, @Coerce Object direction, @Coerce Object definition, CallbackInfoReturnable<Object> cir) {
        if(direction==null) cruising$coverage=DhLodCoverageBridge.capture(cir.getReturnValue());
    }
    @WrapOperation(method = "getRenderSourceForPos", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/dataObjects/transformers/FullDataToRenderDataTransformer;transformFullDataToRenderSource(Lcom/seibel/distanthorizons/core/dataObjects/fullData/sources/FullDataSourceV2;Lcom/seibel/distanthorizons/core/wrapperInterfaces/world/IClientLevelWrapper;Lcom/seibel/distanthorizons/api/interfaces/render/renderDef/AbstractDhApiRenderDefinition;Lcom/seibel/distanthorizons/core/enums/EDhDirection;)Lcom/seibel/distanthorizons/core/dataObjects/render/ColumnRenderSource;"))
    private ColumnRenderSource cruising$readSampleOrigins(FullDataSourceV2 source, IClientLevelWrapper level,
            AbstractDhApiRenderDefinition definition, EDhDirection direction, Operation<ColumnRenderSource> original) {
        if (source != null && direction == null) {
            for (int i = 0; i < source.columnGenerationSteps.size(); i++) {
                byte step = source.columnGenerationSteps.getByte(i);
                if (step == EDhApiWorldGenerationStep.EMPTY.value) continue;
                if (step == EDhApiWorldGenerationStep.DOWN_SAMPLED.value) {
                    cruising$samples = DhLodCoverage.Samples.INHERITED;
                } else {
                    cruising$samples = DhLodCoverage.Samples.GENERATED;
                    break;
                }
            }
        }
        return original.call(source, level, definition, direction);
    }

    @WrapOperation(method = "uploadToGpuAsync", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;whenComplete(Ljava/util/function/BiConsumer;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<LodBufferContainer> cruising$attachCoverage(CompletableFuture<LodBufferContainer> pending,
            BiConsumer<LodBufferContainer, Throwable> publish, Operation<CompletableFuture<LodBufferContainer>> original) {
        var coverage = cruising$coverage;
        var samples = cruising$samples;
        return original.call(pending, (BiConsumer<LodBufferContainer, Throwable>)(buffer, error) -> {
            DhLodCoverage.attach(buffer, coverage);
            DhLodCoverage.attachSamples(buffer, samples);
            publish.accept(buffer, error);
        });
    }
}
