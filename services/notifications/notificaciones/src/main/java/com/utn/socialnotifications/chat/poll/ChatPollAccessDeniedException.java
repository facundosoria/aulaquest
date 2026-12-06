package com.utn.socialnotifications.chat.poll;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The caller may not close the poll. 403.
 */
@ResponseStatus(HttpStatus.FORBIDDEN)
public class ChatPollAccessDeniedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the refusal. */
    public ChatPollAccessDeniedException() {
        super("Solo el creador, un docente o un admin pueden cerrar la encuesta.");
    }
}
