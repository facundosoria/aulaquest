package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Answers a denied {@code @RequirePermission} with the same problem that
 * method security produced for a denied role.
 */
@Component
public class EngineAuthzProblemFactory extends AuthzProblemFactory {

    /** Shared problem builder. */
    private final ProblemDetailsFactory problems;

    /** Creates the factory.
     * @param factory shared problem builder
     */
    public EngineAuthzProblemFactory(ProblemDetailsFactory factory) {
        super();
        this.problems = factory;
    }

    /** Builds the engine access-denied problem for the current request.
     * @return access-denied problem
     */
    @Override
    public ProblemDetail forbidden() {
        return problems.create(HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                GlobalExceptionHandler.ACCESS_DENIED, currentRequest());
    }

    /** Builds the same not-found body as an unknown route or a missing organization.
     * @return route-not-found problem
     */
    @Override
    public ProblemDetail notFound() {
        return problems.create(HttpStatus.NOT_FOUND, "route-not-found", "Route not found",
                "The requested route does not exist.", currentRequest(), EngineErrorCode.ROUTE_NOT_FOUND, Map.of());
    }

    private static HttpServletRequest currentRequest() {
        return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
    }
}
