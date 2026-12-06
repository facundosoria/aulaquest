package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;

/**
 * Builds the domain exception of a T07 client, e.g.
 * {@code LlmProviderException::new} or {@code LlmModelException::new}.
 *
 * @param <E> exception type of the client
 */
@FunctionalInterface
public interface T07ExceptionFactory<E extends BackofficeException> {

    /**
     * Creates the exception.
     *
     * @param status HTTP status for the Backoffice caller
     * @param message actionable message
     * @param cause original failure, may be null
     * @return the exception to throw
     */
    E create(HttpStatus status, String message, Throwable cause);
}
