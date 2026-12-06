package com.utn.tpi.roadmap.common.web;

import java.time.Instant;

/**
 * Envelope de plataforma para un ítem, armado por {@link ApiEnvelopeAdvice}.
 * @param <T> tipo del cuerpo real
 * @param data el cuerpo real de la respuesta
 * @param message texto opcional; vacío en las respuestas normales
 * @param success siempre {@code true} acá
 * @param timestamp instante en que se armó la respuesta
 */
public record ApiEnvelope<T>(T data, String message, boolean success, String timestamp) {

    /**
     * Envuelve un cuerpo exitoso.
     * @param data cuerpo real de la respuesta
     * @param <T> tipo del cuerpo
     * @return el envelope
     */
    public static <T> ApiEnvelope<T> ok(T data) {
        return new ApiEnvelope<>(data, null, true, Instant.now().toString());
    }
}
