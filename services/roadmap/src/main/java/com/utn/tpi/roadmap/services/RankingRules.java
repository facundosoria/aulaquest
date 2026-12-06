package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingEntry.Standing;
import com.utn.tpi.roadmap.models.RankingEntry.Tiebreak;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.models.RankingZone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Reglas del ranking (HU-24, T-24.2, T-45.11): port a Java de
 * {@code ranking.rules.ts} del front, para que el orden, los percentiles
 * y las zonas salgan del backend con los mismos resultados.
 * Funciones puras, sin Spring ni base.
 */
public final class RankingRules {

    /** RF-RNK-09: los percentiles P90/P10 solo se activan con 10 o más inscriptos. */
    private static final int MIN_ENROLLED_PERCENTILES = 10;

    /** Un decil es la décima parte de la cohorte. */
    private static final int DECILE_DIVISOR = 10;

    /** Base del percentil. */
    private static final double PERCENT = 100.0;

    /** Porcentaje de obligatorios superados que exige la promoción (RF-RNK-05). */
    private static final int ALL_MANDATORY_PCT = 100;

    /** Percentil máximo de quienes no integran la zona P90. */
    private static final int BELOW_P90_PERCENTILE = 89;

    /**
     * Cascada de RF-RNK-11: más insignias, menos vidas perdidas, más ejercicios
     * y, por último, quien llegó antes a su XP (sin XP, al final).
     */
    private static final Comparator<Tiebreak> TIEBREAK_ORDER = Comparator
            .comparingInt(Tiebreak::badges).reversed()
            .thenComparingInt(Tiebreak::lostLives)
            .thenComparing(Comparator.comparingInt(Tiebreak::completedExercises).reversed())
            .thenComparing(Tiebreak::xpReachedAt, Comparator.nullsLast(Comparator.naturalOrder()));

    /** Orden del ranking por XP: XP total descendente y, ante empate, la cascada. */
    private static final Comparator<RankingEntry> XP_ORDER = Comparator
            .comparingLong(RankingEntry::totalXp).reversed()
            .thenComparing(RankingEntry::tiebreak, TIEBREAK_ORDER);

    /**
     * Orden por NOTAS (D2, D4): promedio mejores notas desc
     * (nulls last) y la cascada. XP no entra.
     */
    private static final Comparator<RankingEntry> SCORE_ORDER = Comparator
            .comparing(RankingEntry::avgScore, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(RankingEntry::tiebreak, TIEBREAK_ORDER);

    /** Clase de utilidades. */
    private RankingRules() {
    }

    /**
     * Devuelve el comparador según el orden elegido (XP o SCORE).
     * @param order criterio de orden
     * @return comparador correspondiente
     */
    private static Comparator<RankingEntry> comparatorOf(RankingOrder order) {
        return order == RankingOrder.SCORE ? SCORE_ORDER : XP_ORDER;
    }

    /**
     * Indica si la cohorte alcanza el mínimo para mostrar percentiles.
     * @param totalEnrolled inscriptos de la cohorte
     * @return {@code true} con 10 o más inscriptos
     */
    public static boolean activeCutoffs(int totalEnrolled) {
        return totalEnrolled >= MIN_ENROLLED_PERCENTILES;
    }

    /**
     * Ordena la cohorte y asigna los puestos según criterio. Las filas
     * iguales en todos los criterios comparten puesto y la siguiente salta
     * (1, 1, 3), RF-RNK-11; entre ellas se conserva el orden de entrada.
     * @param rows filas de la cohorte, en cualquier orden
     * @param order criterio de orden (XP o SCORE)
     * @return lista nueva ordenada y con puesto
     */
    public static List<RankingEntry> sortCohort(List<RankingEntry> rows, RankingOrder order) {
        Comparator<RankingEntry> comparator = comparatorOf(order);
        List<RankingEntry> sorted = new ArrayList<>(rows);
        sorted.sort(comparator);
        List<RankingEntry> positioned = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            boolean tied = i > 0 && comparator.compare(sorted.get(i - 1), sorted.get(i)) == 0;
            int position = tied ? positioned.get(i - 1).position() : i + 1;
            positioned.add(sorted.get(i).withStanding(new Standing(position, 0, RankingZone.NONE)));
        }
        return positioned;
    }

    /**
     * Ordena la cohorte y completa cada fila con su percentil y su zona.
     * @param rows filas de la cohorte, en cualquier orden
     * @param order criterio de orden (XP o SCORE)
     * @return lista nueva ordenada, con puesto, percentil y zona
     */
    public static List<RankingEntry> rank(List<RankingEntry> rows, RankingOrder order) {
        int total = rows.size();
        return sortCohort(rows, order).stream()
                .map(row -> row.withStanding(new Standing(row.position(),
                        percentileOf(row.position(), total), zoneOf(row.position(), total))))
                .toList();
    }

    /**
     * Ordena primero a quienes cumplen la promoción y limita P90 a ese grupo.
     * @param rows filas de la cohorte, en cualquier orden
     * @param order criterio de orden (XP o SCORE)
     * @param promotionEligible alumnos que cumplen los requisitos de promoción
     * @return lista nueva ordenada, con puesto, percentil y zona
     */
    public static List<RankingEntry> rank(List<RankingEntry> rows, RankingOrder order,
                                          Set<UUID> promotionEligible) {
        int total = rows.size();
        if (!activeCutoffs(total)) {
            return rank(rows, order);
        }
        Comparator<RankingEntry> comparator = Comparator
                .comparing((RankingEntry row) -> !promotionEligible.contains(row.studentId()))
                .thenComparing(comparatorOf(order));
        List<RankingEntry> sorted = new ArrayList<>(rows);
        sorted.sort(comparator);
        long eligibleCount = rows.stream().filter(row -> promotionEligible.contains(row.studentId())).count();
        int eligiblePlaces = (int) Math.min(p90Cutoff(total), eligibleCount);
        List<RankingEntry> ranked = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            RankingEntry row = sorted.get(i);
            boolean tied = i > 0 && comparator.compare(sorted.get(i - 1), row) == 0;
            int position = tied ? ranked.get(i - 1).position() : i + 1;
            RankingZone zone = zoneOf(position, total);
            if (zone == RankingZone.P90 && position > eligiblePlaces) {
                zone = RankingZone.NONE;
            }
            int percentile = percentileOf(position, total);
            if (activeCutoffs(total) && zone != RankingZone.P90) {
                percentile = Math.min(percentile, BELOW_P90_PERCENTILE);
            }
            ranked.add(row.withStanding(new Standing(position, percentile, zone)));
        }
        return ranked;
    }

    /**
     * Percentil real de un puesto (P100 = primero, decrece hacia el último).
     * @param position puesto, desde 1
     * @param totalEnrolled inscriptos de la cohorte
     * @return percentil redondeado; 0 si la cohorte está vacía
     */
    public static int percentileOf(int position, int totalEnrolled) {
        if (totalEnrolled <= 0) {
            return 0;
        }
        return (int) Math.round((totalEnrolled - position + 1) * PERCENT / totalEnrolled);
    }

    /**
     * Zona de un puesto: P90 es el decil superior y P10 el inferior.
     * Sin el mínimo de inscriptos (RF-RNK-09) siempre es {@code NONE}.
     * @param position puesto, desde 1
     * @param totalEnrolled inscriptos de la cohorte
     * @return zona del puesto
     */
    public static RankingZone zoneOf(int position, int totalEnrolled) {
        if (!activeCutoffs(totalEnrolled)) {
            return RankingZone.NONE;
        }
        if (position <= p90Cutoff(totalEnrolled)) {
            return RankingZone.P90;
        }
        if (position >= p10Cutoff(totalEnrolled)) {
            return RankingZone.P10;
        }
        return RankingZone.NONE;
    }

    /**
     * Puesto de corte del decil superior: el último que todavía es P90.
     * Solo tiene sentido si {@link #activeCutoffs(int)} es {@code true}.
     * @param totalEnrolled inscriptos de la cohorte
     * @return último puesto P90
     */
    public static int p90Cutoff(int totalEnrolled) {
        return decileSize(totalEnrolled);
    }

    /**
     * Puesto de corte del decil inferior: el primero que ya es P10.
     * Solo tiene sentido si {@link #activeCutoffs(int)} es {@code true}.
     * @param totalEnrolled inscriptos de la cohorte
     * @return primer puesto P10
     */
    public static int p10Cutoff(int totalEnrolled) {
        return totalEnrolled - decileSize(totalEnrolled) + 1;
    }

    /**
     * Candidato a promoción (RF-RNK-05): P90, nunca perdió una vida y superó
     * el 100 % de los obligatorios.
     * @param zone zona del puesto
     * @param lostLives vidas perdidas históricas
     * @param mandatoryPassedPct obligatorios superados, de 0 a 100
     * @return {@code true} si cumple las tres condiciones
     */
    public static boolean isCandidatePromotion(RankingZone zone, int lostLives, int mandatoryPassedPct) {
        return zone == RankingZone.P90 && lostLives == 0 && mandatoryPassedPct >= ALL_MANDATORY_PCT;
    }

    /**
     * Riesgo de perder la regularidad (RF-RNK-06): P10 y no superó todos
     * los obligatorios.
     * @param zone zona del puesto
     * @param mandatoryPassedPct obligatorios superados, de 0 a 100
     * @return {@code true} si está en P10 con obligatorios pendientes
     */
    public static boolean inRiskRegularity(RankingZone zone, int mandatoryPassedPct) {
        return zone == RankingZone.P10 && mandatoryPassedPct < ALL_MANDATORY_PCT;
    }

    /**
     * Criterio del empate según el orden elegido (XP o SCORE).
     * @param ranked filas ya ordenadas por {@link #rank(List, RankingOrder)}
     * @param order criterio de orden utilizado
     * @return un criterio por fila; {@code null} donde no hubo empate primario
     */
    public static List<RankingTiebreakCriterion> tiebreakCriteria(List<RankingEntry> ranked, RankingOrder order) {
        List<RankingTiebreakCriterion> criteria = new ArrayList<>(ranked.size());
        for (int i = 0; i < ranked.size(); i++) {
            criteria.add(criterionOf(ranked, i, order));
        }
        return criteria;
    }

    private static RankingTiebreakCriterion criterionOf(List<RankingEntry> ranked, int index, RankingOrder order) {
        RankingEntry row = ranked.get(index);
        RankingEntry previous = index > 0 ? ranked.get(index - 1) : null;
        RankingEntry next = index + 1 < ranked.size() ? ranked.get(index + 1) : null;
        if (sharesPosition(row, previous) || sharesPosition(row, next)) {
            return RankingTiebreakCriterion.SHARED;
        }
        RankingEntry neighbor = tiedOnPrimary(row, previous, order) ? previous : next;
        return tiedOnPrimary(row, neighbor, order) ? criterionBetween(row.tiebreak(), neighbor.tiebreak()) : null;
    }

    private static boolean sharesPosition(RankingEntry row, RankingEntry neighbor) {
        return neighbor != null && neighbor.position() == row.position();
    }

    private static boolean tiedOnPrimary(RankingEntry row, RankingEntry neighbor, RankingOrder order) {
        if (neighbor == null) {
            return false;
        }
        if (order == RankingOrder.SCORE) {
            return Objects.equals(row.avgScore(), neighbor.avgScore());
        }
        return row.totalXp() == neighbor.totalXp();
    }

    private static RankingTiebreakCriterion criterionBetween(Tiebreak one, Tiebreak other) {
        if (one.badges() != other.badges()) {
            return RankingTiebreakCriterion.BADGES;
        }
        if (one.lostLives() != other.lostLives()) {
            return RankingTiebreakCriterion.LOST_LIVES;
        }
        if (one.completedExercises() != other.completedExercises()) {
            return RankingTiebreakCriterion.COMPLETED_EXERCISES;
        }
        if (!Objects.equals(one.xpReachedAt(), other.xpReachedAt())) {
            return RankingTiebreakCriterion.REACHED_FIRST;
        }
        return RankingTiebreakCriterion.SHARED;
    }

    private static int decileSize(int totalEnrolled) {
        return Math.max(1, totalEnrolled / DECILE_DIVISOR);
    }
}
