package com.utn.tpi.roadmap.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ventana efectiva: intersección de sección y nodo, con extremos nulos abiertos. */
class AvailabilityWindowTest {

    private final Instant early = Instant.parse("2026-10-01T00:00:00Z");
    private final Instant middle = Instant.parse("2026-10-10T00:00:00Z");
    private final Instant late = Instant.parse("2026-10-20T00:00:00Z");
    private final Instant latest = Instant.parse("2026-10-30T00:00:00Z");

    @Test
    @DisplayName("sin límites en ningún lado la ventana está siempre abierta")
    void noLimitsIsAlwaysOpen() {
        AvailabilityWindow window = AvailabilityWindow.of(null, null, null, null);

        assertNull(window.from());
        assertNull(window.until());
        assertTrue(window.isOpenAt(early));
    }

    @Test
    @DisplayName("toma el inicio más tardío y el fin más temprano")
    void intersectsTheNarrowerRange() {
        AvailabilityWindow window = AvailabilityWindow.of(early, latest, middle, late);

        assertEquals(middle, window.from());
        assertEquals(late, window.until());
    }

    @Test
    @DisplayName("un extremo nulo no limita ese lado")
    void nullSideStaysOpen() {
        AvailabilityWindow window = AvailabilityWindow.of(null, latest, middle, null);

        assertEquals(middle, window.from());
        assertEquals(latest, window.until());
    }

    @Test
    @DisplayName("el inicio es inclusivo y el fin exclusivo")
    void boundariesAreInclusiveStartAndExclusiveEnd() {
        AvailabilityWindow window = AvailabilityWindow.of(middle, late, null, null);

        assertTrue(window.isOpenAt(middle));
        assertFalse(window.isOpenAt(middle.minusSeconds(1)));
        assertFalse(window.isOpenAt(late));
        assertTrue(window.isOpenAt(late.minusSeconds(1)));
    }

    @Test
    @DisplayName("una intersección sin rango queda cerrada")
    void disjointRangesStayClosed() {
        AvailabilityWindow window = AvailabilityWindow.of(late, latest, early, middle);

        assertFalse(window.isOpenAt(early));
        assertFalse(window.isOpenAt(late));
    }
}
