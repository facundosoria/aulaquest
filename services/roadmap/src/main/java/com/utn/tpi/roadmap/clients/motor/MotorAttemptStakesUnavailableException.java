package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * No se pudo saber si el próximo intento arriesga una vida: falta el contexto de
 * organización, el Motor no respondió, rechazó el pedido o no hubo token. Nunca se
 * toma como "el intento es gratis": el gate lo informa como {@code origin_unavailable}
 * y el mapa deja el nodo en {@code no_lives}.
 */
@SuppressWarnings("PMD.CommentSize")
public class MotorAttemptStakesUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /** Clave del mensaje del 503. */
    private static final String CODE = "motor.attempt-stakes-unavailable";

    /**
     * Crea el error con su causa.
     * @param message qué falló
     * @param cause fallo de transporte, de token o respuesta de error
     */
    public MotorAttemptStakesUnavailableException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, new IllegalStateException(message, cause), CODE);
    }

    /**
     * Crea el error sin causa externa.
     * @param message qué falló
     */
    public MotorAttemptStakesUnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, new IllegalStateException(message), CODE);
    }
}
