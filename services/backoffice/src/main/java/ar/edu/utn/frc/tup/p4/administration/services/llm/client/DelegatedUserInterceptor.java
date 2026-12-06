package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Marks the ADMIN who started the call for actor delegation. When the
 * on_behalf_of token option is enabled, the service-token interceptor consumes
 * this marker into the signed token claim; otherwise it stays on the legacy
 * request path. A job, a service or another role is never delegated.
 */
@Slf4j
@NoArgsConstructor
public final class DelegatedUserInterceptor implements ClientHttpRequestInterceptor {

    /** Header that carries the id of the user to llm-service. */
    public static final String HEADER_DELEGATED_USER = "X-Delegated-User";

    /** Authority of the only role C1 lets the Back Office delegate. */
    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    /**
     * {@inheritDoc}
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        HttpHeaders headers = request.getHeaders();
        headers.remove(HEADER_DELEGATED_USER);
        delegatedUser(SecurityContextHolder.getContext().getAuthentication())
                .ifPresent(userId -> headers.set(HEADER_DELEGATED_USER, userId));
        return execution.execute(request, body);
    }

    /**
     * Reads the id of the ADMIN who made the call. A service principal is
     * named after its service id and never holds ROLE_ADMIN.
     *
     * @param authentication the authentication of the current thread, or null
     * @return the user id, empty when the caller is not an authenticated ADMIN
     */
    private static Optional<String> delegatedUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || !isAdmin(authentication)) {
            return Optional.empty();
        }
        String name = authentication.getName() == null ? "" : authentication.getName().trim();
        Optional<String> userId = canonicalUuid(name);
        if (userId.isEmpty()) {
            log.warn("The ADMIN principal is not a canonical UUID; actor delegation is omitted");
        }
        return userId;
    }

    /**
     * Tells whether the caller holds the ADMIN role.
     *
     * @param authentication an authenticated caller
     * @return true when ROLE_ADMIN is among its authorities
     */
    private static boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> ROLE_ADMIN.equals(authority.getAuthority()));
    }

    /**
     * Returns the name as a UUID in its canonical form, the only one
     * llm-service accepts.
     *
     * @param name the trimmed principal name
     * @return the lower-case UUID, empty when the name is not a canonical UUID
     */
    private static Optional<String> canonicalUuid(String name) {
        try {
            // fromString also takes short forms (1-2-3-4-5); keep the canonical one
            String userId = UUID.fromString(name).toString();
            return userId.equalsIgnoreCase(name) ? Optional.of(userId) : Optional.empty();
        } catch (IllegalArgumentException notAUserId) {
            return Optional.empty();
        }
    }
}
