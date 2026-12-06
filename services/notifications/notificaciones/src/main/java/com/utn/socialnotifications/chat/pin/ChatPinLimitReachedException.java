package com.utn.socialnotifications.chat.pin;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * A channel already holds the maximum number of pinned messages.
 */
@ResponseStatus(HttpStatus.CONFLICT)
public class ChatPinLimitReachedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the refusal. */
    public ChatPinLimitReachedException() {
        super("El canal ya tiene el máximo de 3 mensajes anclados.");
    }
}
