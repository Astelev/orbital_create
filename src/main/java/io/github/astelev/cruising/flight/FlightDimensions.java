package io.github.astelev.cruising.flight;
/** Physical planetary surfaces only; Around Planet's orbital cells remain excluded by its adapter. */
public final class FlightDimensions {
 public static boolean allowed(String id){return "minecraft:overworld".equals(id)||"around_planet:moon".equals(id);}
 public static boolean supports(net.minecraft.world.level.Level level){return allowed(level.dimension().location().toString());}
 private FlightDimensions(){}
}
