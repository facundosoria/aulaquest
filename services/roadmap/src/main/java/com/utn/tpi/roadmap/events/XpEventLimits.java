package com.utn.tpi.roadmap.events;

/**
 * Límites de XP aceptados desde el Motor de Desafíos. Un valor negativo o
 * desmesurado contaminaría {@code xp_movement}, {@code total_xp} y el ranking,
 * así que se rechaza en el borde y el evento va a la DLT.
 */
public final class XpEventLimits {

    /**
     * XP máximo por intento. El PAR-01 máximo conocido es 500 y los
     * multiplicadores vigentes no superan un orden de magnitud; un millón
     * deja un margen de dos mil veces y corta payloads corruptos.
     */
    public static final long MAX_XP_PER_EVENT = 1_000_000L;

    /** Clase utilitaria sin instancias. */
    private XpEventLimits() {
    }

    /**
     * Indica si un valor de XP o de XP objetivo es aceptable.
     * @param xp XP recibido; {@code null} no es válido
     * @return true si está entre 0 y {@link #MAX_XP_PER_EVENT}, inclusive
     */
    public static boolean isValid(Long xp) {
        return xp != null && xp >= 0 && xp <= MAX_XP_PER_EVENT;
    }
}
