package io.github.astelev.cruising.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2", remap = false)
public abstract class PreserveGeneratedColumnsMixin {
    @Shadow @Final public ByteArrayList columnGenerationSteps;

    @WrapOperation(method = "downsampleFromOneAboveDetailLevel", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/bytes/ByteArrayList;set(IB)B"), require = 2)
    private byte cruising$preserveColumnMetadata(ByteArrayList metadata, int column, byte value,
            Operation<Byte> original, @Share("generated") LocalBooleanRef generated) {
        if (metadata == columnGenerationSteps) {
            byte step = metadata.getByte(column);
            generated.set(step != EDhApiWorldGenerationStep.EMPTY.value
                    && step != EDhApiWorldGenerationStep.DOWN_SAMPLED.value);
        }
        return generated.get() ? metadata.getByte(column) : original.call(metadata, column, value);
    }

    // DH also considers all-zero columns empty. A generated air column is valid terrain.
    @ModifyVariable(method = "downsampleFromOneAboveDetailLevel", at = @At("LOAD"), name = "downSampleColumn")
    private boolean cruising$preserveColumnData(boolean copy, @Share("generated") LocalBooleanRef generated) {
        return copy && !generated.get();
    }
}
