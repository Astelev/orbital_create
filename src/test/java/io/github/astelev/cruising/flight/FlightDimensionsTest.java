package io.github.astelev.cruising.flight;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FlightDimensionsTest {
 @Test void allowPhysicalEarthAndMoonWithoutEnablingUnrelatedDimensions(){assertTrue(FlightDimensions.allowed("minecraft:overworld"));assertTrue(FlightDimensions.allowed("around_planet:moon"));assertFalse(FlightDimensions.allowed("minecraft:the_nether"));assertFalse(FlightDimensions.allowed("minecraft:the_end"));assertFalse(FlightDimensions.allowed("other:moon"));}
}
