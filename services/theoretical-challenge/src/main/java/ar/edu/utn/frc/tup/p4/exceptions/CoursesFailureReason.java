package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.UnknownContentTypeException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import java.util.Optional;

/**
 * Por que fallo una consulta al Tema 02 (Cursos), y que cuenta como falla (HU23).
 *
 * <p>Es el unico lugar que decide que es una falla de Cursos: lo usan {@code CoursesCallGuard}, para
 * responder 503 y contar la metrica, y el breaker, para decidir cuando dejar de llamar. Con un solo
 * criterio no puede pasar que la metrica cuente algo que el breaker no ve, o al reves.</p>
 *
 * <p>Se clasifica por la causa y no solo por el tipo de la excepcion: cuando el {@code RestClient} no
 * puede leer el cuerpo de una respuesta tira una {@code RestClientException} generica, y la causa dice
 * si el cuerpo estaba roto o si la conexion se corto mientras llegaba.</p>
 *
 * <p>Un 4xx no es una falla: Cursos contesto, y que significa la respuesta lo decide el puerto que hace
 * la consulta. Tampoco lo es un error que no se reconoce: se deja pasar tal cual.</p>
 */
public enum CoursesFailureReason {

    /** Se agoto el tiempo limite de conexion o de lectura. */
    TIMEOUT,
    /** No se pudo conectar, o la conexion se corto mientras llegaba la respuesta. */
    CONNECTION,
    /** Cursos o el gateway respondieron 5xx. */
    SERVER_ERROR,
    /** Cursos respondio, pero el cuerpo no se puede leer: JSON roto o un Content-Type inesperado. */
    INVALID_RESPONSE,
    /** El breaker estaba abierto y no se llamo a Cursos. */
    CIRCUIT_OPEN,
    /** No se pudo obtener el token de servicio: Cursos no se llamo. */
    TOKEN,
    /** El gateway o Cursos rechazaron nuestro token (401 despues de renovarlo, o 403): es configuracion nuestra. */
    REJECTED;

    /**
     * El valor de la etiqueta {@code reason} de la metrica.
     *
     * @return el nombre en minuscula
     */
    public String tag() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Que falla de Cursos es esta, si es una.
     *
     * <p>{@link #CIRCUIT_OPEN}, {@link #TOKEN} y {@link #REJECTED} no salen de aca, y por eso el breaker no
     * los cuenta: el primero es del breaker, el segundo es una falla antes de llamar a Cursos y el tercero
     * es un error de configuracion nuestro, que no dice nada sobre si Cursos esta sano.</p>
     *
     * @param failure lo que tiro la llamada
     * @return el motivo, o vacio si no es una falla de Cursos (un 4xx, o un error que no se reconoce)
     */
    public static Optional<CoursesFailureReason> of(final Throwable failure) {
        // La falla del token puede tener una IOException en su cadena (no se pudo conectar con el endpoint
        // del token), pero no es de Cursos: se descarta antes de mirar las causas.
        if (failure instanceof HttpClientErrorException || failure instanceof ServiceTokenException
                || failure instanceof ServiceTokenUnavailableException) {
            return Optional.empty();
        }
        if (failure instanceof HttpServerErrorException) {
            return Optional.of(SERVER_ERROR);
        }
        // La causa de transporte se mira antes que el error de lectura: si la conexion se corta mientras
        // Jackson lee el cuerpo, Spring lo informa como un cuerpo que no se pudo leer, pero lo que paso es
        // que se cayo la conexion. En Jackson 3 un JSON mal formado no es una IOException, asi que una
        // IOException en la cadena es siempre transporte.
        if (causedBy(failure, HttpTimeoutException.class) || causedBy(failure, SocketTimeoutException.class)) {
            return Optional.of(TIMEOUT);
        }
        if (failure instanceof ResourceAccessException || causedBy(failure, IOException.class)) {
            return Optional.of(CONNECTION);
        }
        if (failure instanceof UnknownContentTypeException || failure instanceof InvalidCoursesResponseException
                || causedBy(failure, HttpMessageNotReadableException.class)) {
            return Optional.of(INVALID_RESPONSE);
        }
        return Optional.empty();
    }

    /**
     * Si es una falla de Cursos: lo que el breaker cuenta en contra.
     *
     * @param failure lo que tiro la llamada
     * @return true si es una falla de Cursos
     */
    public static boolean isCoursesFailure(final Throwable failure) {
        return of(failure).isPresent();
    }

    private static boolean causedBy(final Throwable failure, final Class<? extends Throwable> type) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
