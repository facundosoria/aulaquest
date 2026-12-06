package com.utn.tpi.roadmap.dtos;

/**
 * Límites de validación del catálogo de insignias (HU-20, T-20.2), iguales a
 * los de las columnas de {@code badge}. Viven acá para que las anotaciones de
 * {@link BadgeDtos} no usen números mágicos.
 */
public final class BadgeValidation {

    /** Largo máximo del nombre. */
    public static final int NAME_MAX_LENGTH = 255;

    /** Largo máximo de la descripción. */
    public static final int DESCRIPTION_MAX_LENGTH = 1000;

    /** Clase de constantes. */
    private BadgeValidation() {
    }
}
