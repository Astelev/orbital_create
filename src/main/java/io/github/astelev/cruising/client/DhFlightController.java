package io.github.astelev.cruising.client;

import io.github.astelev.cruising.CruisingSpeed;
import io.github.astelev.cruising.compat.dh.DhFlightConfig;
import io.github.astelev.cruising.compat.dh.DhFlightState;
import io.github.astelev.cruising.compat.dh.FallbackBiomeColors;
import io.github.astelev.cruising.compat.dh.FlightLodPolicy;
import io.github.astelev.cruising.compat.dh.FlightMotionSampler;
import io.github.astelev.cruising.compat.dh.progressive.ProgressiveConfig;
import io.github.astelev.cruising.flight.FlightDimensions;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.Arrays;
import java.util.Locale;

@EventBusSubscriber(modid = CruisingSpeed.MODID, value = Dist.CLIENT)
public final class DhFlightController {
    private static FlightLodPolicy generationPolicy;
    private static final FlightMotionSampler motionSampler = new FlightMotionSampler();
    private static long lastLogMillis;
    private static volatile boolean active;
    private static net.minecraft.client.multiplayer.ClientLevel sampledLevel;

    private DhFlightController() {}

    @SubscribeEvent
    public static void onUnload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() == sampledLevel) {
            sampledLevel = null;
            active = false;
            DhFlightState.publish(false, 0);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        boolean eligible = mc.level != null && mc.player != null && mc.gameRenderer.getMainCamera().isInitialized()
                && ModList.get().isLoaded("distanthorizons")
                && DhFlightConfig.ENABLED.getAsBoolean() && DhFlightConfig.MODIFY_DH.getAsBoolean()
                && FlightDimensions.supports(mc.level);
        if (!eligible || mc.level != sampledLevel) {
            if (active) DhFlightState.publish(false, 0);
            active = false;
            sampledLevel = eligible ? mc.level : null;
            motionSampler.reset();
            generationPolicy = null;
            if (!eligible) return;
        }
        long now = System.nanoTime() / 1_000_000L;
        var position = mc.gameRenderer.getMainCamera().getPosition();
        boolean high = ClientFlightView.isActive(mc.level) || position.y > DhFlightConfig.ADAPT_ABOVE_Y.getAsInt();
        var motion = motionSampler.sample(position.x, position.y, position.z, now);
        double speed = motion.speed();
        int detail = DhFlightConfig.COARSE_DETAIL.getAsInt();
        double threshold = DhFlightConfig.FAST_SPEED.get();
        long quiet = DhFlightConfig.QUIET_SECONDS.getAsInt() * 1000L;
        long interval = DhFlightConfig.REFINE_SECONDS.getAsInt() * 1000L;
        if (generationPolicy == null || !generationPolicy.matches(detail, threshold, quiet, interval)) {
            generationPolicy = new FlightLodPolicy(detail, threshold, quiet, interval);
        }
        int preferred = 0;
        if (ProgressiveConfig.enabled()) {
            preferred = Math.min(generationPolicy.sample(high, speed, now), ProgressiveConfig.INITIAL_DETAIL.getAsInt());
        } else if (ProgressiveConfig.flightCoverage() && surfacePlan()) {
            preferred = generationPolicy.coverageDetail(speed, now);
        }
        if (!high && preferred == 0) {
            if (active) DhFlightState.publish(false, 0);
            active = false;
            return;
        }
        active = true;
        DhFlightState.travelVelocity(DhFlightConfig.FORWARD_PRIORITY.getAsBoolean()?motion.xVelocity():0,
                DhFlightConfig.FORWARD_PRIORITY.getAsBoolean()?motion.zVelocity():0);
        DhFlightState.publish(true, preferred);
        if (DhFlightConfig.DIAGNOSTICS.getAsBoolean() && now - lastLogMillis >= 30_000) {
            lastLogMillis = now;
            CruisingSpeed.LOGGER.info("Flight LOD: native render detail, preferred generation cell={} blocks, cameraSpeed={} blocks/s, DH generation gate={}, {}",
                    1 << DhFlightState.minimumDetail(), Math.round(speed), DhFlightState.recentGate(), serverTiming());
        }
    }

    @SubscribeEvent
    public static void debugText(CustomizeGuiOverlayEvent.DebugText event) {
        if (active && DhFlightConfig.DIAGNOSTICS.getAsBoolean()) {
            event.getLeft().add("CruisingSpeed LOD: native render; preferred generation cell " + (1 << DhFlightState.minimumDetail())
                    + " blocks; DH gate " + DhFlightState.recentGate());
            event.getLeft().add("CruisingSpeed " + serverTiming());
            if (DhFlightConfig.FALLBACK_PLANE.getAsBoolean() && DhFlightConfig.FALLBACK_BIOMES.getAsBoolean()) {
                event.getLeft().add("CruisingSpeed surface biomes: " + FallbackBiomeColors.knownCount() + "/"
                        + FallbackBiomeColors.WIDTH * FallbackBiomeColors.WIDTH + " cells");
            }
        }
    }

    private static boolean surfacePlan() {
        return com.seibel.distanthorizons.core.config.Config.Common.WorldGenerator.generatorPlan.get().surfaceGenEnabled;
    }

    private static String serverTiming() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) {
            return "server timing unavailable (multiplayer)";
        }
        long[] ticks = server.getTickTimesNanos().clone();
        Arrays.sort(ticks);
        double average = Arrays.stream(ticks).average().orElse(0) / 1_000_000.0;
        double p99 = ticks[Math.max(0, (int) Math.ceil(ticks.length * 0.99) - 1)] / 1_000_000.0;
        return String.format(Locale.ROOT, "server avg %.1f ms / p99 %.1f ms (DH limits: 25 / 50)", average, p99);
    }

}
