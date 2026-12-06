package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.security.CallerDeniedException;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * El {@code code} y los {@code params} de un {@link ResponseStatusException} (issue #93).
 *
 * <p>Un {@link TheoryException} trae los suyos. El resto sale con el generico de su status hasta que el
 * rechazo reciba un codigo propio.</p>
 *
 * @param code   el codigo estable
 * @param params los datos variables, vacio si no hay
 */
record RejectionCode(TheoryErrorCode code, Map<String, Object> params) {

    /** El {@code params.reason} de un 403 por rol. */
    private static final String ROLE = "role";

    /**
     * Resuelve el codigo de un rechazo.
     *
     * @param ex el rechazo
     * @return su codigo y sus params
     */
    static RejectionCode of(final ResponseStatusException ex) {
        final Map<String, Object> params = new LinkedHashMap<>();
        if (ex instanceof TheoryException theory) {
            params.putAll(theory.params());
            return new RejectionCode(theory.code(), params);
        }
        if (ex instanceof CoursesUnavailableException courses) {
            params.put("dependency", "courses");
            params.put("retryAfterSeconds", courses.retryAfterSeconds());
            return new RejectionCode(TheoryErrorCode.SERVICE_UNAVAILABLE, params);
        }
        if (ex instanceof OwnershipDeniedException denied && denied.code().isPresent()) {
            return new RejectionCode(denied.code().get(), params);
        }
        final TheoryErrorCode code = TheoryErrorCode.genericFor(HttpStatus.valueOf(ex.getStatusCode().value()));
        if (code == TheoryErrorCode.FORBIDDEN) {
            params.put("reason", forbiddenReason(ex));
        }
        return new RejectionCode(code, params);
    }

    /**
     * Por que se nego el acceso: el mismo valor que la metrica {@code teoricos.access.denied}.
     *
     * @param ex el rechazo
     * @return {@code ownership}, {@code caller} o {@code role}
     */
    static String forbiddenReason(final ResponseStatusException ex) {
        if (ex instanceof OwnershipDeniedException) {
            return "ownership";
        }
        return ex instanceof CallerDeniedException ? "caller" : ROLE;
    }
}
