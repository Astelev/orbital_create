package io.github.astelev.cruising.mixin.dh;

import io.github.astelev.cruising.client.FallbackPlaneRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.LodRenderer", remap = false)
public abstract class FallbackPlaneMixin {
    // Draw into the LOD target after opaque terrain, before SSAO, transparency,
    // fog and compositing. This is not a final screen-color overlay.
    @Inject(method = "renderTerrain(Lcom/seibel/distanthorizons/api/interfaces/render/renderDef/IDhApiTerrainRenderer;Lcom/seibel/distanthorizons/core/render/RenderBufferHandler;Lcom/seibel/distanthorizons/core/render/RenderParam;Lcom/seibel/distanthorizons/api/enums/rendering/EDhApiTerrainRenderPass;)V", at = @At("TAIL"))
    private void cruising$fillUnrenderedSurface(@Coerce Object terrainRenderer, @Coerce Object buffers,
                                               @Coerce Object params, com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass pass, CallbackInfo ci) {
        if (pass==com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass.OPAQUE) FallbackPlaneRenderer.render(params);
    }
}
