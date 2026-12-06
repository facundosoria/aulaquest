package com.utn.tpi.roadmap.clients.inventory;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Respuesta del endpoint liviano de vidas del Gate (acta v1 §3.1).
 * El wire es snake_case: {@code current_lives} y {@code reserved_lives}. Se
 * acepta el camelCase del acta por alias como red de seguridad de transición.
 * @param currentLives vidas actuales
 * @param reservedLives vidas reservadas por intentos abiertos
 */
record LivesAvailabilityResponse(
        @JsonProperty("current_lives") @JsonAlias("currentLives") Integer currentLives,
        @JsonProperty("reserved_lives") @JsonAlias("reservedLives") Integer reservedLives) {
}
