package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the organization context injected by the trusted API Gateway.
 */
public final class OrganizationContext {

    /** Gateway header carrying the verified organization identifier. */
    public static final String ORGANIZATION_HEADER = "X-Organization-Id";

    /** Query parameter with which a service credential asserts its organization. */
    public static final String ORGANIZATION_QUERY_PARAM = "organization_id";

    /** Number of {@code organization_id} values a caller may send. */
    private static final int MAX_ORGANIZATION_VALUES = 1;

    /** Invalid organization assertion detail. */
    private static final String ORGANIZATION_QUERY_INVALID = "organization_id must be a single valid UUID";

    private OrganizationContext() {
    }

    /**
     * Returns the organization supplied by the Gateway for the current request.
     *
     * @return the identifier, or empty for platform and non-request threads
     */
    public static Optional<UUID> currentOrganizationId() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return Optional.empty();
        }
        String value = servletAttributes.getRequest().getHeader(ORGANIZATION_HEADER);
        if (!StringUtils.hasText(value)) {
            return Optional.empty();
        }
        return Optional.of(parseOrganizationId(value, ORGANIZATION_HEADER));
    }

    /**
     * Requires an organization context for an organization-owned operation.
     *
     * @return the current organization identifier
     */
    public static UUID requireOrganizationId() {
        Optional<UUID> organizationId = currentOrganizationId();
        if (organizationId.isEmpty()) {
            throw new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_REQUIRED,
                    Map.of(), "Organization context is required");
        }
        assertQueryMatches(organizationId.get());
        return organizationId.get();
    }

    /**
     * Requires the trusted Gateway organization header and compares an optional
     * query assertion.
     * The query never supplies or replaces the header context.
     *
     * @return organization identifier from the Gateway header
     */
    public static UUID requireOrganizationIdOrServiceAssertion() {
        return requireOrganizationId();
    }

    /**
     * Compares the optional query assertion to the trusted organization header.
     *
     * @param organizationId organization resolved from the Gateway header
     */
    private static void assertQueryMatches(UUID organizationId) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return;
        }
        String[] values = servletAttributes.getRequest().getParameterValues(ORGANIZATION_QUERY_PARAM);
        if (values == null || values.length == 0) {
            return;
        }
        if (values.length != MAX_ORGANIZATION_VALUES || !StringUtils.hasText(values[0])) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.VALIDATION_INVALID_FORMAT,
                    Map.of("field", ORGANIZATION_QUERY_PARAM), ORGANIZATION_QUERY_INVALID);
        }
        UUID assertedOrganizationId = parseOrganizationId(values[0], ORGANIZATION_QUERY_PARAM);
        if (!organizationId.equals(assertedOrganizationId)) {
            throw new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_MISMATCH,
                    Map.of("field", ORGANIZATION_QUERY_PARAM),
                    "organization_id does not match the organization context");
        }
    }

    private static UUID parseOrganizationId(String value, String field) {
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.VALIDATION_INVALID_FORMAT,
                    Map.of("field", field), field + " must be a valid UUID", exception);
        }
    }

    /**
     * Resolves the organization of a catalogue read; a service credential without
     * organization (a background refresh) and a thread outside any request
     * (a scheduled job) read the global catalogue instead.
     *
     * @return the organization, or empty for a service or a job reading the globals
     */
    public static Optional<UUID> organizationOrGlobalForService() {
        Optional<UUID> organizationId = currentOrganizationId();
        if (organizationId.isPresent()) {
            assertQueryMatches(organizationId.get());
        }
        return organizationId;
    }

    /**
     * Prevents organization users from reading or changing platform-owned parameters.
     */
    public static void requirePlatformContext() {
        if (currentOrganizationId().isPresent()) {
            throw new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.FORBIDDEN,
                    "This operation requires platform context");
        }
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes
                && servletAttributes.getRequest().getParameterValues(ORGANIZATION_QUERY_PARAM) != null) {
            throw new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_REQUIRED,
                    Map.of(), "Organization context is required for organization-scoped operations");
        }
    }
}
