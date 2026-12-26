package io.github.astelev.cruising.compat.dh.progressive;

import com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

/** Used only on the tree's retrieval worker. DH owns admission, futures, pruning and publication. */
public final class FlightSurfaceRequests {
    private static final int CHECKS = 8;
    private static final long PULSE_NS = 100_000_000L;
    private final LinkedHashMap<Long, Long> checked = new LinkedHashMap<>();
    private final Set<Long> offered = new HashSet<>();
    private long nextCheck = Long.MIN_VALUE;

    public Comparator<Long> prioritize(LodQuadTree tree, GeneratedFullDataSourceProvider provider,
            ProgressiveQueueAccess queue, int preferred, ArrayList<Long> positions,
            Set<Long> queued, Comparator<Long> distance) {
        long now = System.nanoTime();
        byte level = (byte)(6 + preferred);
        if (now >= nextCheck) {
            nextCheck = now + PULSE_NS;
            offered.clear();
            // DH can request only leaves for a new hole. Add at most one common surface
            // per footprint, including for leaves already waiting when the player accelerated.
            var candidates = new HashSet<Long>();
            collect(positions, level, candidates);
            collect(queued, level, candidates);
            candidates.removeAll(queued);
            for (Long pos : positions) candidates.remove(pos);
            var nearby = new ArrayList<Long>();
            for (Long parent : candidates) {
                if (now >= checked.getOrDefault(parent, Long.MIN_VALUE)
                        && tree.isSectionPosInBounds(parent)) nearby.add(parent);
            }
            nearby.sort(distance);
            for (int i = 0; i < Math.min(CHECKS, nearby.size()); i++) {
                Long parent = nearby.get(i);
                if (!queue.cruising$previewAllowed(parent) || !provider.isRetrievalAllowed(parent)) {
                    remember(parent, now + 2_000_000_000L);
                    continue;
                }
                var missing = provider.getPositionsToRetrieve(parent, level);
                if (missing == null) break;
                if (missing.contains(parent.longValue())) offered.add(parent);
                else remember(parent, now + 30_000_000_000L);
            }
        }
        // A busy provider may admit only one section per pass. Keep the remaining
        // candidates eligible until the next probe, without another database read.
        for (Long parent : offered) {
            if (DhSectionPos.getDetailLevel(parent) == level && tree.isSectionPosInBounds(parent)
                    && !queued.contains(parent) && !positions.contains(parent)) positions.add(parent);
        }
        return Comparator.<Long>comparingInt(pos ->
                ProgressivePriority.score(0, DhSectionPos.getDetailLevel(pos) - 6, preferred, true))
                .thenComparing(distance);
    }

    public void afterAdmission(Set<Long> queued) {
        if (offered.isEmpty()) return;
        long retry = System.nanoTime() + 2_000_000_000L;
        offered.removeIf(parent -> {
            if (!queued.contains(parent)) return false;
            // Allow time for the native provider to commit the result.
            remember(parent, retry);
            return true;
        });
    }

    private void remember(Long pos, long expiry) {
        checked.put(pos, expiry);
        if (checked.size() > 1024) checked.pollFirstEntry();
    }

    private static void collect(Iterable<Long> positions, byte level, Set<Long> parents) {
        for (Long pos : positions) {
            if (DhSectionPos.getDetailLevel(pos) < level)
                parents.add(DhSectionPos.convertToDetailLevel(pos, level));
        }
    }
}
