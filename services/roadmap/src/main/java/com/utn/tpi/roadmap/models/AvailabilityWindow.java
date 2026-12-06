package com.utn.tpi.roadmap.models;

import java.time.Instant;
import java.util.Objects;

/**
 * Ventana de disponibilidad efectiva de un nodo: la intersección de la ventana
 * de su sección con la del propio nodo. Cada límite nulo significa que ese
 * extremo queda abierto; el inicio es inclusivo y el fin, exclusivo.
 * @param from inicio de la ventana; nulo si no tiene límite inferior
 * @param until fin de la ventana; nulo si no tiene límite superior
 */
public record AvailabilityWindow(Instant from, Instant until) {

    /**
     * Arma la intersección de las ventanas de sección y nodo.
     * @param sectionFrom inicio de la sección, o nulo
     * @param sectionUntil fin de la sección, o nulo
     * @param nodeFrom inicio del nodo, o nulo
     * @param nodeUntil fin del nodo, o nulo
     * @return la ventana efectiva
     */
    public static AvailabilityWindow of(Instant sectionFrom, Instant sectionUntil,
                                        Instant nodeFrom, Instant nodeUntil) {
        return new AvailabilityWindow(latest(sectionFrom, nodeFrom), earliest(sectionUntil, nodeUntil));
    }

    /**
     * Indica si la ventana está abierta en el instante dado.
     * @param now instante a evaluar; no puede ser nulo
     * @return true si está dentro de la ventana
     */
    public boolean isOpenAt(Instant now) {
        Objects.requireNonNull(now, "now");
        if (from != null && now.isBefore(from)) {
            return false;
        }
        return until == null || now.isBefore(until);
    }

    private static Instant latest(Instant first, Instant second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.isAfter(second) ? first : second;
    }

    private static Instant earliest(Instant first, Instant second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.isBefore(second) ? first : second;
    }
}
