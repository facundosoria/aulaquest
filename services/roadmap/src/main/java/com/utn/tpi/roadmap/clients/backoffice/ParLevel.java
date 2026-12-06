package com.utn.tpi.roadmap.clients.backoffice;

/**
 * PAR-09: un umbral de la curva de niveles del contrato Backoffice.
 * @param level número de nivel
 * @param xpRequired XP acumulado necesario para alcanzarlo
 */
public record ParLevel(int level, int xpRequired) {
}
