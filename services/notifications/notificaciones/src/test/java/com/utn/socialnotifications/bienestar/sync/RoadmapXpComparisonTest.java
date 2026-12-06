package com.utn.socialnotifications.bienestar.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.bienestar.sync.RoadmapXpComparison.XpPosition;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RoadmapXpComparisonTest {

    @Test
    void returnsNothingWhenNobodyHasExperience() {
        assertTrue(RoadmapXpComparison.compare(Map.of(), 10).isEmpty());
    }

    @Test
    void smallCoursesGetTheMedianAndNoPercentile() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        Map<UUID, Integer> xp = new LinkedHashMap<>();
        xp.put(first, 100);
        xp.put(second, 300);
        xp.put(third, 200);

        Map<UUID, XpPosition> positions = RoadmapXpComparison.compare(xp, 10);

        assertEquals(200, positions.get(first).median());
        assertNull(positions.get(first).percentile());
        assertNull(positions.get(third).percentile());
    }

    @Test
    void anEvenCohortAveragesTheTwoMiddleValues() {
        Map<UUID, Integer> xp = new LinkedHashMap<>();
        xp.put(UUID.randomUUID(), 100);
        xp.put(UUID.randomUUID(), 200);

        assertEquals(150, RoadmapXpComparison.compare(xp, 10).values().iterator().next().median());
    }

    @Test
    void largeCoursesGetAMidRankPercentile() {
        Map<UUID, Integer> xp = new LinkedHashMap<>();
        UUID lowest = UUID.randomUUID();
        UUID highest = UUID.randomUUID();
        xp.put(lowest, 0);
        for (int i = 1; i < 9; i++) {
            xp.put(UUID.randomUUID(), i * 100);
        }
        xp.put(highest, 900);

        Map<UUID, XpPosition> positions = RoadmapXpComparison.compare(xp, 10);

        assertEquals(5, positions.get(lowest).percentile());
        assertEquals(95, positions.get(highest).percentile());
    }

    @Test
    void tiesShareTheSamePercentile() {
        Map<UUID, Integer> xp = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            xp.put(UUID.randomUUID(), 500);
        }

        RoadmapXpComparison.compare(xp, 10).values()
                .forEach(position -> assertEquals(50, position.percentile()));
    }
}
