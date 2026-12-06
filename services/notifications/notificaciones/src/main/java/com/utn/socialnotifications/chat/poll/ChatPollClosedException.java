package com.utn.socialnotifications.chat.poll;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The poll no longer accepts votes. 409.
 */
@ResponseStatus(HttpStatus.CONFLICT)
public class ChatPollClosedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the refusal. */
    public ChatPollClosedException() {
        super("La encuesta ya está cerrada.");
    }
}
