package com.utn.socialnotifications.chat.audio;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The attachment row exists but its file is no longer in storage.
 */
@ResponseStatus(HttpStatus.NOT_FOUND)
@SuppressWarnings("PMD.CommentSize")
public class AudioFileNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the miss. */
    public AudioFileNotFoundException() {
        super("El archivo de audio no existe.");
    }
}
