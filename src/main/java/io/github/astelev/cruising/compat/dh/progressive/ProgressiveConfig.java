package io.github.astelev.cruising.compat.dh.progressive;

import net.neoforged.neoforge.common.ModConfigSpec;
import io.github.astelev.cruising.compat.dh.DhFlightConfig;

/** Common settings also apply to a dedicated DH server, without loading client classes. */
public final class ProgressiveConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED,PROFILE,LEGACY,CHUNK_UPDATE_IDLE_WAIT;
    public static final ModConfigSpec.IntValue INITIAL_DETAIL,RADIUS,PENDING;
    static {
        var b=new ModConfigSpec.Builder();b.push("dhProgressive");
        ENABLED=b.comment("Prefer coarse terrain during fast travel in DH 3.5. Also controls the optional legacy scheduler.").define("enabled",true);
        LEGACY=b.comment("Opt into the pre-3.5 staged request scheduler. DH 3.5 native surface generation and coverage scheduling are used by default, including with existing configs.").define("legacyStagedScheduling",false);
        INITIAL_DETAIL=b.comment("Legacy scheduler only. First surface cell exponent: 3 means 8-block cells, then 4/2/1.").defineInRange("initialDataDetail",3,1,4);
        RADIUS=b.comment("Preview priority radius in blocks, measured to each source footprint.").defineInRange("previewRadiusBlocks",1024,128,4096);
        PENDING=b.comment("Maximum deferred fine requests per provider; shared parents are bounded separately.").defineInRange("maxDeferredRequests",128,16,512);
        PROFILE=b.comment("Diagnostic phase timings for native DH chunk generation, CPU time, disk request wait, lighting and LOD conversion. No generation policy changes.").define("profileChunkGeneration",false);
        b.pop();b.push("dhChunkUpdates");
        CHUNK_UPDATE_IDLE_WAIT=b.comment("Let the DH 3.5 chunk-update worker wait briefly when debounce or executor backpressure prevents progress. Preserves native debounce, queue bounds and server protection. Disable only for comparison.").define("avoidIdlePolling",true);
        b.pop();SPEC=b.build();
    }
    public static boolean flightCoverage(){return SPEC.isLoaded() && ENABLED.getAsBoolean() && !LEGACY.getAsBoolean();}
    public static boolean enabled(){return SPEC.isLoaded() && ENABLED.getAsBoolean() && LEGACY.getAsBoolean()
            && (!DhFlightConfig.SPEC.isLoaded() || DhFlightConfig.ENABLED.getAsBoolean() && DhFlightConfig.MODIFY_DH.getAsBoolean());}
    private ProgressiveConfig(){}
}
