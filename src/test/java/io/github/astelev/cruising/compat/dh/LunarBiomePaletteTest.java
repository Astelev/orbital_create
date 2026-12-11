package io.github.astelev.cruising.compat.dh;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LunarBiomePaletteTest {
 @Test void fourLunarBiomesHaveDistinctGrayColorsAndUsefulHeights(){var colors=new java.util.HashSet<Integer>();for(var id:new String[]{"moon_plains","moon_mare","moon_crater_mountains","moon_crater_basin"}){String key="around_planet:"+id;assertTrue(LunarBiomePalette.color(key)>=0);assertTrue(LunarBiomePalette.height(key)>0);colors.add(LunarBiomePalette.color(key));}assertEquals(4,colors.size());assertEquals(60,LunarBiomePalette.height("around_planet:moon_mare"));assertTrue(LunarBiomePalette.height("around_planet:moon_crater_mountains")>LunarBiomePalette.height("around_planet:moon_plains"));assertTrue(LunarBiomePalette.height("around_planet:moon_crater_basin")<60);}
 @Test void unknownLunarCellsRemainGrayAndOtherWorldsRetainConfiguredColor(){assertEquals(0x999999,LunarBiomePalette.fallback("around_planet:moon",0x338833));assertEquals(123,LunarBiomePalette.fallback("minecraft:overworld",123));assertEquals(123,LunarBiomePalette.fallback(null,123));}
 @Test void unknownAndVanillaBiomesKeepExistingHandling(){assertEquals(-1,LunarBiomePalette.color("minecraft:plains"));assertEquals(-1,LunarBiomePalette.color(null));assertEquals(-1,LunarBiomePalette.height("other:moon_mare"));}
}
