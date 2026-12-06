package com.utn.tpi.roadmap.clients.backoffice;

/**
 * PAR-01: XP base por dificultad, con las claves del contrato Backoffice.
 * @param easy XP de un desafío easy
 * @param medium XP de un desafío medium
 * @param hard XP de un desafío hard
 */
public record ParBaseXp(int easy, int medium, int hard) {
}
