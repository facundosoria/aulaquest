package com.utn.socialnotifications.bienestar.api;

/**
 * Quick balance of the four pillars.
 *
 * @param promedio average note of the calculated pillars.
 * @param objetivo note at which a pillar counts as above the objective.
 * @param sobreObjetivo pillars at or above the objective.
 * @param total pillars considered.
 */
public record WellbeingPillarBalance(
        Double promedio,
        Integer objetivo,
        Integer sobreObjetivo,
        Integer total) {
}
