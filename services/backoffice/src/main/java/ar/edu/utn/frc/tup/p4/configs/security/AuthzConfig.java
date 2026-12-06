package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.authz.AuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Wiring of the Identity authz-starter: the service token it uses to ask Users
 * for the permissions of a person and the shape of its 403 and 404 answers.
 */
@Configuration
public class AuthzConfig {

    /** Audience of the token the starter presents to Users. */
    static final String USERS_AUDIENCE = "users-service";

    /** Scope that lets a service read the effective permissions of a person. */
    static final String AUTHZ_READ_SCOPE = "users.authz.read";

    /** Problem type of an authorization denial. */
    private static final String ACCESS_DENIED_TYPE = "https://tpi.utn.frc/errors/access-denied";

    /** Problem type of a resource that does not exist for the caller. */
    private static final String NOT_FOUND_TYPE = "https://tpi.utn.frc/errors/route-not-found";

    /** Message of every 403, the same one the security edge answers. */
    private static final String FORBIDDEN_MESSAGE = "Access denied: insufficient permissions";

    /** Message of every 404, the same one the organization context answers. */
    private static final String NOT_FOUND_MESSAGE = "Resource not found";

    /**
     * Gives the starter the Backoffice's own client_credentials token, never the
     * credential of a person.
     *
     * @param tokenSupplier source of cached Backoffice service tokens
     * @return the provider the starter calls before each request to Users
     */
    @Bean
    public ServiceTokenProvider authzServiceTokenProvider(
            UsersAuthorizationTokenSupplier tokenSupplier) {
        return tokenSupplier::token;
    }

    /**
     * Keeps the ErrorApi fields in the starter's problem answers so a permission
     * denial reads like every other Backoffice error.
     *
     * @return the factory the starter uses for its 403 and 404
     */
    @Bean
    public AuthzProblemFactory authzProblemFactory() {
        return new AuthzProblemFactory() {
            @Override
            public ProblemDetail notFound() {
                return problem(HttpStatus.NOT_FOUND, NOT_FOUND_TYPE, NOT_FOUND_MESSAGE);
            }

            @Override
            public ProblemDetail forbidden() {
                return problem(HttpStatus.FORBIDDEN, ACCESS_DENIED_TYPE, FORBIDDEN_MESSAGE);
            }
        };
    }

    private static ProblemDetail problem(HttpStatus status, String type, String message) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message);
        problem.setTitle(status.getReasonPhrase());
        problem.setType(URI.create(type));
        problem.setProperty("timestamp", LocalDateTime.now().format(DateTimeFormatter.ISO_DATE_TIME));
        problem.setProperty("error", status.getReasonPhrase());
        problem.setProperty("message", message);
        return problem;
    }
}
