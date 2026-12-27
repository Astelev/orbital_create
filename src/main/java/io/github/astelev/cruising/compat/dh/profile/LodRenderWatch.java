package io.github.astelev.cruising.compat.dh.profile;

/** One local region at a time. Coordinates are Minecraft block X/Z. */
public record LodRenderWatch(int x, int z) {
    public static final int RADIUS = 384;
    private static volatile LodRenderWatch active;

    public static LodRenderWatch active() { return active; }

    public static void set(LodRenderWatch watch) { active = watch; }

    public boolean intersects(int minX, int minZ, int width) {
        return minX <= x + RADIUS && minX + width > x - RADIUS
                && minZ <= z + RADIUS && minZ + width > z - RADIUS;
    }
}
