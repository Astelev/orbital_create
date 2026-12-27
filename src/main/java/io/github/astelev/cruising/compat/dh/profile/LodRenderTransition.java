package io.github.astelev.cruising.compat.dh.profile;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;

@Name("cruising.LodRenderTransition")
@Label("DH visible LOD transition")
@Category({"Cruising", "Distant Horizons"})
@StackTrace(false)
public final class LodRenderTransition extends Event {
    public String transition;
    public String dimension;
    public int cameraX;
    public int cameraZ;
    public boolean approaching;
    public int sectionX;
    public int sectionZ;
    public int replacementX;
    public int replacementZ;
    public boolean watched;
    public int oldCellBlocks;
    public int newCellBlocks;
    public int expectedCellBlocks;
    public int affectedSections;
    public String oldSamples;
    public String newSamples;
}
