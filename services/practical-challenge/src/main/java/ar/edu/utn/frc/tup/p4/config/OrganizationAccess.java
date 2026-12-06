package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.CallerContext;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Objects;
import java.util.UUID;

/**
 * Applies organization ownership checks to database resources.
 */
@Component
public final class OrganizationAccess {

    /** Gateway principal type for person requests. */
    private static final String USER_PRINCIPAL = "user";

    /** Gateway principal type for service requests. */
    private static final String SERVICE_PRINCIPAL = "service";

    /** Gateway principal type for assessment requests. */
    private static final String ASSESSMENT_PRINCIPAL = "assessment";

    /** Shared organization resource guard. */
    private final ResourceOrgGuard guard;

    /** Header names configured for the authorization starter. */
    private final GatewayHeaders headers;

    /**
     * Creates the organization access policy.
     * @param resourceGuard shared organization resource guard
     * @param authorizationProperties configured authorization header names
     * @param orgProperties compatibility bean
     */
    @SuppressWarnings("PMD.UnusedFormalParameter") // kept for existing callers; isolation is always enforced
    public OrganizationAccess(ResourceOrgGuard resourceGuard, AuthzProperties authorizationProperties,
                              OrganizationProperties orgProperties) {
        this.guard = resourceGuard;
        this.headers = new GatewayHeaders(authorizationProperties);
    }

    /**
     * Captures the gateway organization when a person creates a root challenge.
     * @return organization from a valid person request; a request without one is
     *         answered with the generic 404
     */
    public UUID organizationForNewChallenge() {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return null;
        }
        String userId = request.getHeader(headers.userId());
        UUID organizationId = headers.uuid(request.getHeader(headers.organizationId()));
        boolean person = USER_PRINCIPAL.equals(request.getHeader(headers.principalType()))
                && userId != null && !userId.isBlank();
        if (person && organizationId != null) {
            return organizationId;
        }
        throw new ResourceNotFoundException();
    }

    /**
     * Reads the current person's trusted organization identity.
     * @return organization of the authenticated person
     */
    public UUID currentPersonOrganization() {
        HttpServletRequest request = currentRequest();
        if (request == null
                || !USER_PRINCIPAL.equals(request.getHeader(headers.principalType()))) {
            throw new ResourceNotFoundException();
        }
        AuthzIdentity identity = headers.identity(request);
        if (!identity.valid() || identity.organizationId() == null) {
            throw new ResourceNotFoundException();
        }
        return identity.organizationId();
    }

    /**
     * Reads the current service's organization from the gateway header,
     * derived from the signed service-token claim.
     * @return organization of the authenticated service; anything else is
     *         answered with the generic 404
     */
    public UUID currentServiceOrganization() {
        HttpServletRequest request = currentRequest();
        if (request == null
                || !SERVICE_PRINCIPAL.equals(request.getHeader(headers.principalType()))) {
            throw new ResourceNotFoundException();
        }
        UUID organizationId = headers.uuid(request.getHeader(headers.organizationId()));
        if (organizationId == null) {
            throw new ResourceNotFoundException();
        }
        return organizationId;
    }

    /**
     * Reports whether tenant filtering is active.
     * @return {@code true} only in enforcing mode, never in shadow mode
     */
    public boolean isMultiOrgMode() {
        return true;
    }

    /**
     * Uses the starter's generic 404 when a tenant resource is absent
     * in multi-organization mode.
     * @param legacyNotFound the response used while multi-organization mode is off
     * @return the organization-safe or legacy not-found exception
     */
    public RuntimeException missingResource(RuntimeException legacyNotFound) {
        return new ResourceNotFoundException();
    }

    /**
     * Checks the current person against a loaded challenge's organization.
     * @param challenge challenge aggregate loaded from this service
     */
    public void requireChallenge(PracticalChallengeEntity challenge) {
        requireChallengeChecked(challenge);
    }

    private void requireChallengeChecked(PracticalChallengeEntity challenge) {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return;
        }
        String type = request.getHeader(headers.principalType());
        if (USER_PRINCIPAL.equals(type)) {
            guard.require(CallerContext.person(headers.identity(request)),
                    challenge, PracticalChallengeEntity::getOrganizationId);
        } else if (SERVICE_PRINCIPAL.equals(type)) {
            if (!Objects.equals(headers.uuid(request.getHeader(headers.organizationId())),
                    challenge.getOrganizationId())) {
                throw new ResourceNotFoundException();
            }
        } else {
            throw new ResourceNotFoundException();
        }
    }

    /**
     * Checks the current caller against a loaded attempt's organization.
     * @param attempt attempt aggregate loaded from this service
     */
    public void requireAttempt(AttemptEntity attempt) {
        requireAttemptChecked(attempt);
    }

    private void requireAttemptChecked(AttemptEntity attempt) {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return;
        }
        String type = request.getHeader(headers.principalType());
        if (USER_PRINCIPAL.equals(type)) {
            guard.require(CallerContext.person(headers.identity(request)),
                    attempt, AttemptEntity::getOrganizationId);
        } else if (ASSESSMENT_PRINCIPAL.equals(type)) {
            UUID attemptId = headers.uuid(request.getHeader(headers.attemptId()));
            CallerContext caller = CallerContext.assessment(attemptId, attempt.getOrganizationId(),
                    headers.assessmentScopes(request), headers.identity(request));
            guard.requireAssessmentAttempt(caller, attempt, row -> headers.uuid(row.getId()), AttemptEntity::getOrganizationId);
        } else if (SERVICE_PRINCIPAL.equals(type)
                && !Objects.equals(headers.uuid(request.getHeader(headers.organizationId())),
                        attempt.getOrganizationId())) {
            throw new ResourceNotFoundException();
        } else if (!SERVICE_PRINCIPAL.equals(type)) {
            throw new ResourceNotFoundException();
        }
    }

    private HttpServletRequest currentRequest() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }
}
