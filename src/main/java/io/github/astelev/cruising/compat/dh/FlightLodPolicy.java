package io.github.astelev.cruising.compat.dh;

/** Time-based refinement independent of client frame rate and DH worker threads. */
public final class FlightLodPolicy {
    private final int coarseDetail;
    private final double fastSpeed;
    private final long quietDelay;
    private final long refineInterval;
    private boolean active;
    private long lastFastTime;
    private boolean covering;
    private long lastTravel;

    public FlightLodPolicy(int coarseDetail, double fastSpeed, long quietDelay, long refineInterval) {
        if (coarseDetail < 0 || coarseDetail > 6 || !Double.isFinite(fastSpeed) || fastSpeed <= 0
                || quietDelay < 0 || refineInterval <= 0) {
            throw new IllegalArgumentException("Invalid flight LOD settings");
        }
        this.coarseDetail = coarseDetail;
        this.fastSpeed = fastSpeed;
        this.quietDelay = quietDelay;
        this.refineInterval = refineInterval;
    }

    public boolean matches(int detail, double speed, long quiet, long interval) {
        return coarseDetail == detail && fastSpeed == speed && quietDelay == quiet && refineInterval == interval;
    }

    /** Native 3.5 refines on spare capacity. Release the preference after the quiet period. */
    public int coverageDetail(double speed, long nowMillis) {
        if (Double.isFinite(speed) && speed >= fastSpeed) {
            covering = true;
            lastTravel = nowMillis;
        } else if (nowMillis < lastTravel || nowMillis - lastTravel >= quietDelay) {
            covering = false;
        }
        return covering ? coarseDetail : 0;
    }

    public int sample(boolean inSkyFlight, double speed, long nowMillis) {
        if (!inSkyFlight) {
            active = false;
            return 0;
        }
        if (!active || !Double.isFinite(speed) || speed >= fastSpeed) {
            lastFastTime = nowMillis;
        }
        active = true;
        long quietTime = Math.max(0, nowMillis - lastFastTime);
        long refinementSteps = quietTime < quietDelay ? 0 : 1 + (quietTime - quietDelay) / refineInterval;
        return (int) Math.max(0, coarseDetail - refinementSteps);
    }
}
