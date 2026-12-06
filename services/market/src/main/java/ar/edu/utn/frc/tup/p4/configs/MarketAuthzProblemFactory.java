package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationContextMissingException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.Map;

/**
 * Answers the denials of the authz starter with Mercado's own error body.
 * The starter's exception handler is {@code final} and only accepts a
 * {@link ProblemDetail}, so each problem is built with the common
 * {@link ErrorApiFactory} (the same builder as the controller advice and the
 * security entry points) and carried over field by field: the RFC 9457 members
 * as such and {@code request_id}, {@code timestamp}, {@code code},
 * {@code params}, {@code error}, {@code message} and {@code errors} as
 * extension members, in the order of {@link ErrorApi}.
 */
@NoArgsConstructor
public class MarketAuthzProblemFactory extends AuthzProblemFactory {

    /**
     * Detail of every 403 for a missing role or permission, shared with the
     * controller advice so both answers read the same.
     */
    public static final String ACCESS_DENIED_DETAIL =
            "Acceso denegado: permisos insuficientes para la operación solicitada.";

    /**
     * The answer for a resource of another organization: the one of an
     * unknown route, so it does not tell the resource exists.
     *
     * @return the {@code 404 route-not-found} problem
     */
    @Override
    public ProblemDetail notFound() {
        return problem(ErrorApiFactory.build("route-not-found", HttpStatus.NOT_FOUND, MarketErrorCode.ROUTE_NOT_FOUND,
                Map.of(), OrganizationContextMissingException.DETAIL, currentRequest()));
    }

    /**
     * The answer for a person without the permission, equal to the one the
     * role check gave before.
     *
     * @return the {@code 403 access-denied} problem
     */
    @Override
    public ProblemDetail forbidden() {
        return problem(ErrorApiFactory.build("access-denied", HttpStatus.FORBIDDEN, MarketErrorCode.FORBIDDEN,
                Map.of(), ACCESS_DENIED_DETAIL, currentRequest()));
    }

    /**
     * Carries an {@link ErrorApi} over to a {@link ProblemDetail}.
     *
     * @param body the Mercado error body
     * @return the same body as a problem
     */
    private static ProblemDetail problem(ErrorApi body) {
        ProblemDetail problem = ProblemDetail.forStatus(body.getStatus());
        problem.setType(URI.create(body.getType()));
        problem.setTitle(body.getTitle());
        problem.setDetail(body.getDetail());
        if (body.getInstance() != null) {
            problem.setInstance(URI.create(body.getInstance()));
        }
        if (body.getRequestId() != null) {
            problem.setProperty("request_id", body.getRequestId());
        }
        problem.setProperty("timestamp", body.getTimestamp());
        problem.setProperty("code", body.getCode().name());
        problem.setProperty("params", body.getParams());
        problem.setProperty("error", body.getError());
        problem.setProperty("message", body.getMessage());
        problem.setProperty("errors", body.getErrors());
        return problem;
    }

    /**
     * Reads the request being served, if any.
     *
     * @return the current servlet request, or {@code null} outside a request
     */
    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest() : null;
    }
}
