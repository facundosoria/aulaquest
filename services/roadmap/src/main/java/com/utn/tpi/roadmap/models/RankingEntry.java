package com.utn.tpi.roadmap.models;

import java.time.Instant;
import java.util.UUID;

/**
 * Fila del ranking de una cohorte (HU-24), todavía sin identidad.
 * @param studentId alumno de la fila
 * @param totalXp XP acumulado en el curso (ledger propio)
 * @param avgScore mejor nota promedio (T-45.11), o null
 * @param tiebreak datos de desempate (RF-RNK-11)
 * @param standing puesto, percentil y zona que salen del orden
 */
public record RankingEntry(UUID studentId, long totalXp, Double avgScore, Tiebreak tiebreak, Standing standing) {

    /**
     * Datos de desempate, en el orden de la cascada (RF-RNK-11).
     * @param badges insignias ganadas: más es mejor
     * @param lostLives vidas perdidas históricas: menos es mejor
     * @param completedExercises ejercicios superados: más es mejor
     * @param xpReachedAt último movimiento de XP, truncado al segundo: antes es
     *                    mejor; null si nunca sumó XP
     */
    public record Tiebreak(int badges, int lostLives, int completedExercises, Instant xpReachedAt) {
    }

    /**
     * Lo que se deriva del orden de la cohorte.
     * @param position puesto, desde 1; 0 si todavía no se ordenó
     * @param percentile percentil real del puesto (100 = primero)
     * @param zone zona del puesto
     */
    public record Standing(int position, int percentile, RankingZone zone) {

        /** Fila todavía sin ordenar. */
        public static final Standing UNRANKED = new Standing(0, 0, RankingZone.NONE);
    }

    /**
     * Copia de la fila con el puesto, el percentil y la zona indicados.
     * @param newStanding resultado de ordenar la cohorte
     * @return la fila con su lugar en el ranking
     */
    public RankingEntry withStanding(Standing newStanding) {
        return new RankingEntry(studentId, totalXp, avgScore, tiebreak, newStanding);
    }

    /**
     * Puesto de la fila.
     * @return puesto, desde 1; 0 si todavía no se ordenó
     */
    public int position() {
        return standing.position();
    }

    /**
     * Percentil de la fila.
     * @return percentil real del puesto
     */
    public int percentile() {
        return standing.percentile();
    }

    /**
     * Zona de la fila.
     * @return zona del puesto
     */
    public RankingZone zone() {
        return standing.zone();
    }
}
