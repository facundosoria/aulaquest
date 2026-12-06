package com.utn.tpi.roadmap.clients.backoffice;

/**
 * PAR-12: vidas iniciales y máximas del contrato Backoffice.
 * @param initialLives vidas con las que arranca un alumno
 * @param maxLives techo de vidas por alumno
 */
public record ParLives(int initialLives, int maxLives) {
}
