package ar.edu.utn.frc.tup.p4.community.support;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Builds the identity headers the API gateway injects, for MockMvc tests. The
 * service does not validate JWTs (DEC-08): {@code GatewayIdentityFilter} trusts
 * these headers, so a test only has to send them.
 *
 * <p>Two usage modes, both producing the same headers:
 * <ol>
 *   <li>As a {@link RequestPostProcessor}, with {@code .with(...)}:
 *   <pre>{@code
 * mvc.perform(get("/api/community/whoami")
 *         .with(IdentityRequests.asUser(userId, "STUDENT")))
 *         .andExpect(status().isOk());
 *   }</pre></li>
 *   <li>As a plain header builder, with {@code .headers(...)} on the request:
 *   <pre>{@code
 * mvc.perform(get("/api/community/internal")
 *         .headers(IdentityRequests.serviceHeaders("users-service")))
 *         .andExpect(status().isOk());
 *   }</pre></li>
 * </ol>
 *
 * <p>A service is recognised by {@code X-Principal-Type: service} plus a
 * non-blank {@code X-Service-Id}; the scope {@code MS} grants {@code ROLE_MS}
 * (needed by {@code /internal}), so the service helpers always include it and
 * append any extra scopes after it.
 */
public final class IdentityRequests {

    /** Principal type header value for a person. */
    private static final String TYPE_USER = "user";

    /** Principal type header value for a service. */
    private static final String TYPE_SERVICE = "service";

    /** Scope marker that makes the filter grant {@code ROLE_MS}. */
    private static final String MS_SCOPE = "MS";

    private IdentityRequests() {
    }

    /**
     * Authenticates the request as a person.
     * @param userId id of the person
     * @param roles roles without the {@code ROLE_} prefix, for example {@code STUDENT}
     * @return a post-processor adding the user identity headers
     */
    public static RequestPostProcessor asUser(final UUID userId, final String... roles) {
        return request -> {
            userHeaders(userId, roles).forEach((name, values) -> values.forEach(v -> request.addHeader(name, v)));
            return request;
        };
    }

    /**
     * Authenticates the request as a calling service (always with the {@code MS} scope).
     * @param serviceId id of the service, for example {@code users-service}
     * @param scopes extra scopes besides {@code MS}
     * @return a post-processor adding the service identity headers
     */
    public static RequestPostProcessor asService(final String serviceId, final String... scopes) {
        return request -> {
            serviceHeaders(serviceId, scopes).forEach((name, values) -> values.forEach(v -> request.addHeader(name, v)));
            return request;
        };
    }

    /**
     * Adds the gateway correlation id header.
     * @param requestId correlation id
     * @return a post-processor adding {@code X-Request-Id}
     */
    public static RequestPostProcessor withRequestId(final String requestId) {
        return request -> {
            request.addHeader(IdentityHeaders.REQUEST_ID, requestId);
            return request;
        };
    }

    /**
     * Header-builder form of {@link #asUser}.
     * @param userId id of the person
     * @param roles roles without the {@code ROLE_} prefix
     * @return the user identity headers
     */
    public static HttpHeaders userHeaders(final UUID userId, final String... roles) {
        final HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, TYPE_USER);
        headers.add(IdentityHeaders.USER_ID, userId.toString());
        headers.add(IdentityHeaders.USER_ROLES, String.join(",", roles));
        headers.add(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORGANIZATION_ID.toString());
        return headers;
    }

    /**
     * Header-builder form of {@link #asService}.
     * @param serviceId id of the service
     * @param scopes extra scopes besides {@code MS}
     * @return the service identity headers
     */
    public static HttpHeaders serviceHeaders(final String serviceId, final String... scopes) {
        final List<String> all = new ArrayList<>();
        all.add(MS_SCOPE);
        for (final String scope : scopes) {
            if (!MS_SCOPE.equals(scope)) {
                all.add(scope);
            }
        }
        final HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, TYPE_SERVICE);
        headers.add(IdentityHeaders.SERVICE_ID, serviceId);
        headers.add(IdentityHeaders.SERVICE_SCOPES, String.join(",", all));
        headers.add(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORGANIZATION_ID.toString());
        return headers;
    }
}
