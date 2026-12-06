package com.utn.socialnotifications.chat.broadcast;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * A diffusion campaign does not exist or does not belong to the caller.
 */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class BroadcastNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the miss. */
    public BroadcastNotFoundException() {
        super("Difusión no encontrada.");
    }
}
