package io.github.astelev.cruising.compat.dh.profile;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Detailed per-column hooks are installed only in the diagnostic artifact, not the normal build.
 */
public final class DiagnosticMixinPlugin implements IMixinConfigPlugin {
  private static final Set<String> DETAILED =
      Set.of(
          "GenerationHeightFinderProfileMixin",
          "GenerationTaskProfileMixin",
          "GenerationRoughPartsProfileMixin",
          "GenerationMaterialProfileMixin",
          "LodRenderTraceMixin");

  @Override
  public boolean shouldApplyMixin(String target, String mixin) {
    if (!DETAILED.contains(mixin.substring(mixin.lastIndexOf('.') + 1))) return true;
    return Boolean.parseBoolean(
        System.getProperty(
            "cruising.generationDiagnostics",
            Boolean.toString(getClass().getResource("/cruising-generation-diagnostic") != null)));
  }

  @Override
  public void onLoad(String name) {}

  @Override
  public String getRefMapperConfig() {
    return null;
  }

  @Override
  public void acceptTargets(Set<String> own, Set<String> other) {}

  @Override
  public List<String> getMixins() {
    return null;
  }

  @Override
  public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}

  @Override
  public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
