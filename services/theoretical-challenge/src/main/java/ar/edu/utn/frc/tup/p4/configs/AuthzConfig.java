package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.controllers.ProblemBody;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.net.URI;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * HU112 - How this service plugs into Identity's {@code authz-starter}.
 *
 * <ul>
 *     <li>{@link LegacyAuthorization}: the role decision of the {@code off} and {@code shadow} modes, with the role
 *     normalization the gateway filter already applies (upper case), so both modes keep today's behavior.</li>
 *     <li>{@link AuthzProblemFactory}: the starter's 403 and 404 with the very same {@code ErrorApi} body this service
 *     answers everywhere else, so the front reads {@code code} as always.</li>
 * </ul>
 */
@Configuration
public class AuthzConfig {

    /** The metric of denied calls, the same one the role denials use, with {@code reason=permission}. */
    static final String DENIED_METRIC = "teoricos.access.denied";

    /**
     * The legacy role decision: a valid person with any of the roles, compared in upper case like
     * {@code GatewayIdentityFilter} does.
     *
     * @return the role policy of the {@code off} and {@code shadow} modes
     */
    @Bean
    public LegacyAuthorization authzLegacyAuthorization() {
        return (identity, roles) -> identity.valid() && (roles.length == 0 || hasAnyRole(identity, roles));
    }

    /**
     * The starter's errors with this service's contract.
     *
     * @param clock    the application clock
     * @param registry the metrics registry
     * @return the problem factory the starter's exception handler uses
     */
    @Bean
    public AuthzProblemFactory authzProblemFactory(final Clock clock, final MeterRegistry registry) {
        return new AuthzProblemFactory() {
            @Override
            public ProblemDetail notFound() {
                return problem(ProblemBody.of(clock.instant(), HttpStatus.NOT_FOUND, TheoryErrorCode.NOT_FOUND,
                        OrganizationGuard.NO_CONTEXT, Map.of(), List.of()));
            }

            @Override
            public ProblemDetail forbidden() {
                registry.counter(DENIED_METRIC, "reason", "permission").increment();
                return problem(ProblemBody.of(clock.instant(), HttpStatus.FORBIDDEN, TheoryErrorCode.FORBIDDEN,
                        "No tenes permiso para esta operacion", Map.of("reason", "permission"), List.of()));
            }
        };
    }

    private static boolean hasAnyRole(final AuthzIdentity identity, final String... roles) {
        return Arrays.stream(roles).anyMatch(role -> identity.roles().stream()
                .anyMatch(held -> held.toUpperCase(Locale.ROOT).equals(role)));
    }

    /**
     * An {@code ErrorApi} as the starter's {@code ProblemDetail}, field by field and in the same order, so the JSON is
     * the one {@code ApiExceptionHandler} writes.
     *
     * @param body the body of this service's contract
     * @return the same body as a problem detail
     */
    static ProblemDetail problem(final ErrorApi body) {
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(body.getStatus()),
                body.getDetail());
        problem.setType(URI.create(body.getType()));
        problem.setTitle(body.getTitle());
        if (body.getInstance() != null) {
            problem.setInstance(URI.create(body.getInstance()));
        }
        problem.setProperty("code", body.getCode());
        problem.setProperty("params", body.getParams());
        problem.setProperty("errors", body.getErrors());
        problem.setProperty("timestamp", body.getTimestamp());
        problem.setProperty("error", body.getError());
        problem.setProperty("message", body.getMessage());
        return problem;
    }
}
