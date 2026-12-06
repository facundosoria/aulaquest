package ar.edu.utn.frc.tup.p4.clients;

import org.springframework.http.HttpStatus;

/** Integration failure while reading or validating parameters in Backoffice. */
@SuppressWarnings({"PMD.CommentRequired", "PMD.MissingSerialVersionUID"})
public class BackofficeParameterException extends RuntimeException {

    private final HttpStatus status;

    public BackofficeParameterException(String message, HttpStatus status, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public BackofficeParameterException(String message, HttpStatus status) {
        this(message, status, null);
    }

    public HttpStatus getStatus() {
        return status;
    }
}
