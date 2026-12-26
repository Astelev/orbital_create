package io.github.astelev.cruising.mixin.dh;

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
    @Inject(method = {"loadQueuedSections", "startQueuedRetrievalTasks"}, at = @At("HEAD"))
    private void cruising$snapshotTravel(CallbackInfo ci) {
        DhGenerationPriority.beginSort(com.seibel.distanthorizons.core.render.CameraZoom.INSTANCE.magnification <= 1);
    }

    @Inject(method = {"loadQueuedSections", "startQueuedRetrievalTasks"}, at = @At("RETURN"))
    private void cruising$finishTravelSort(CallbackInfo ci) {
        DhGenerationPriority.endSort();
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
