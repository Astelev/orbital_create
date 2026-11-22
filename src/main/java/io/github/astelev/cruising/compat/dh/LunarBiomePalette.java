package io.github.astelev.cruising.compat.dh;
/** Optional Around Planet IDs, recognized before the generic cold/snow palette. No dependency. */
public final class LunarBiomePalette {
 public static int color(String id){if(id==null)return -1;return switch(id){case "around_planet:moon_plains"->0xaaa8a3;case "around_planet:moon_mare"->0x676972;case "around_planet:moon_crater_mountains"->0xc0bcb4;case "around_planet:moon_crater_basin"->0x8b8884;case "around_planet:moon"->0x999999;default->-1;};}
 public static int height(String id){if(id==null)return -1;return switch(id){case "around_planet:moon_plains"->88;case "around_planet:moon_mare"->60;case "around_planet:moon_crater_mountains"->130;case "around_planet:moon_crater_basin"->32;case "around_planet:moon"->60;default->-1;};}
 public static int fallback(String dimension,int configured){return "around_planet:moon".equals(dimension)?0x999999:configured;}
 private LunarBiomePalette(){}
}
