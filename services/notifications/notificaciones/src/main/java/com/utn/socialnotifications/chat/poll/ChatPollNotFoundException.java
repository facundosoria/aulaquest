package com.utn.socialnotifications.chat.poll;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * No poll with that id. 404.
 */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class ChatPollNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the miss. */
    public ChatPollNotFoundException() {
        super("Encuesta no encontrada.");
    }
}
