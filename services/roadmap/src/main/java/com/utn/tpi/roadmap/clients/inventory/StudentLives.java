package com.utn.tpi.roadmap.clients.inventory;

import java.util.UUID;

/**
 * Disponibilidad de vidas de un alumno en un curso.
 * @param courseId curso consultado
 * @param studentId alumno consultado
 * @param currentLives vidas actuales informadas por Accounting
 * @param reservedLives vidas retenidas por intentos abiertos
 */
public record StudentLives(UUID courseId, UUID studentId, int currentLives, int reservedLives) {

    /**
     * Indica si el alumno puede iniciar un desafío que exige vidas
     * (RF-REC-04, T-15.4). Cuentan las vidas libres: una vida reservada
     * ya está en juego en otro intento abierto.
     * @return {@code true} si le queda alguna vida sin reservar
     */
    public boolean hasLives() {
        return freeLives() > 0;
    }

    /**
     * Vidas vigentes que no están reservadas por un intento abierto.
     * @return vidas que puede poner en juego al iniciar un desafío
     */
    public int freeLives() {
        return currentLives - reservedLives;
    }
}
