package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Resolves the organization asserted by the gateway or an event consumer. */
@Component
@SuppressWarnings({"PMD.AssignmentToNonFinalStatic", "PMD.CommentSize"})
public class OrganizationScope {

    /** Diagnostic logger for organization context resolution. */
    private static final Logger LOGGER = LoggerFactory.getLogger(OrganizationScope.class);

    /** Organization carried by the gateway after removing client supplied headers. */
    public static final String HEADER = "X-Organization-Id";

    /** Gateway principal type header value representing service-to-service calls. */
    private static final String SERVICE_PRINCIPAL = "service";

    /** Explicit organization while processing an asynchronous event. */
    private static final ThreadLocal<UUID> EVENT_ORGANIZATION = new ThreadLocal<>();

    /** Legacy test fixtures exercise the service without gateway headers. */
    private static boolean requireContext;

    /** Configures whether authenticated HTTP requests require an organization.
     * @param required whether a gateway organization header is mandatory
     */
    public OrganizationScope(@Value("${app.organization.require-context:true}") boolean required) {
        requireContext = required;
    }

    /** Overrides whether HTTP requests require an organization (for testing).
     * @param required whether an organization context is mandatory
     */
    public static void setRequireContext(boolean required) {
        requireContext = required;
    }

    /** Returns the active organization; null means an internal, non-HTTP call.
     * @return active organization or null for internal work
     */
    public static UUID current() {
        UUID eventOrganization = EVENT_ORGANIZATION.get();
        if (eventOrganization != null) {
            return eventOrganization;
        }
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        return resolveRequest(attributes.getRequest());
    }

    private static UUID resolveRequest(HttpServletRequest request) {
        String principalType = request.getHeader(IdentityHeaders.PRINCIPAL_TYPE);
        if (SERVICE_PRINCIPAL.equals(principalType)) {
            return resolveService(request);
        }
        return resolveUser(request);
    }

    private static UUID resolveService(HttpServletRequest request) {
        String rawHeader = request.getHeader(HEADER);
        if (rawHeader == null || rawHeader.isBlank()) {
            LOGGER.warn("Service principal request to '{}' omitted {}; rejecting it",
                    request.getRequestURI(), HEADER);
            throw OrganizationScopeException.required();
        }

        UUID headerOrganization = parseUuid(rawHeader);
        String[] queryValues = request.getParameterValues("organization_id");
        if (queryValues != null) {
            for (String queryValue : queryValues) {
                UUID queryOrganization = parseUuid(queryValue);
                if (!headerOrganization.equals(queryOrganization)) {
                    throw OrganizationScopeException.mismatch();
                }
            }
        }
        return headerOrganization;
    }

    private static UUID resolveUser(HttpServletRequest request) {
        String raw = request.getHeader(HEADER);
        if (raw == null || raw.isBlank()) {
            if (!requireContext) {
                return null;
            }
            throw notFound(null);
        }
        return parseUuid(raw);
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Organization identifier is malformed");
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Organization identifier is malformed", exception);
        }
    }

    /** Returns the organization that will own a new Course Base.
     * @return the request organization; a call without one is rejected as not found
     */
    public static UUID forCreation() {
        return requireCurrent();
    }

    /** Returns the request organization or rejects an organization-scoped operation without one.
     * @return required request organization
     */
    public static UUID requireCurrent() {
        UUID organizationId = current();
        if (organizationId == null) {
            throw notFound(null);
        }
        return organizationId;
    }

    /** Hides a resource owned by another organization as a missing resource.
     * @param resourceOrganizationId organization stored on the resource
     */
    public static void requireVisible(UUID resourceOrganizationId) {
        UUID organizationId = current();
        if (organizationId != null && !organizationId.equals(resourceOrganizationId)) {
            throw notFound(null);
        }
    }

    /** Runs event work under the organization asserted by its envelope.
     * @param organizationId trusted organization from the event
     * @param action event handling work
     */
    public static void withEventOrganization(UUID organizationId, Runnable action) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Event organization_id is required");
        }
        UUID previous = EVENT_ORGANIZATION.get();
        EVENT_ORGANIZATION.set(organizationId);
        try {
            action.run();
        } finally {
            if (previous == null) {
                EVENT_ORGANIZATION.remove();
            } else {
                EVENT_ORGANIZATION.set(previous);
            }
        }
    }

    private static ResponseStatusException notFound(Throwable cause) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found", cause);
    }
}
