package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Names of the gateway headers, as configured for the authorization starter. */
final class GatewayHeaders {

    /** Textual shape of a UUID. */
    private static final String UUID_SHAPE = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";

    /** Header names configured for the authorization starter. */
    private final AuthzProperties properties;

    /**
     * Creates the reader.
     * @param authorizationProperties configured authorization header names
     */
    GatewayHeaders(AuthzProperties authorizationProperties) {
        this.properties = authorizationProperties;
    }

    /**
     * Name of the header that carries the principal type.
     * @return the header name
     */
    String principalType() {
        return properties.getHeaders().getPrincipalType();
    }

    /**
     * Name of the header that carries the organization.
     * @return the header name
     */
    String organizationId() {
        return properties.getHeaders().getOrganizationId();
    }

    /**
     * Name of the header that carries the user.
     * @return the header name
     */
    String userId() {
        return properties.getHeaders().getUserId();
    }

    /**
     * Name of the header that carries the attempt.
     * @return the header name
     */
    String attemptId() {
        return properties.getHeaders().getAttemptId();
    }

    /**
     * Reads the caller identity from the request headers.
     * @param request current request
     * @return the identity the gateway injected
     */
    AuthzIdentity identity(HttpServletRequest request) {
        return AuthzIdentity.from(request, properties.getHeaders());
    }

    /**
     * Reads the assessment scopes the gateway granted to the request.
     * @param request current request
     * @return the scopes, empty when the header is missing or blank
     */
    Set<String> assessmentScopes(HttpServletRequest request) {
        String scopes = request.getHeader(IdentityHeaders.ASSESSMENT_SCOPES);
        if (scopes == null || scopes.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(scopes.split(",")).map(String::trim).filter(scope -> !scope.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Parses a header value as a UUID.
     * @param value header value, possibly null
     * @return the UUID, or null when the value is missing or is not one
     */
    UUID uuid(String value) {
        if (value == null || !value.matches(UUID_SHAPE)) {
            return null;
        }
        return UUID.fromString(value);
    }
}
