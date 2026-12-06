package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;

/**
 * Authorization of the evidence read model (TML-021, TML-023, issue #76).
 *
 * <p>Teacher-facing read and write endpoints check their permission (or the legacy role during rollout), and the course
 * check delegates on {@link TeachingCourseAccessPolicy}, which asks the authoritative
 * course source (T02) whether that professor holds an active teaching assignment in
 * the cohort retained by the attempt. Permission mode does not bypass this assignment.
 * Every unconfirmed
 * answer — foreign professor, student, inactive assignment, missing cohort, unknown
 * role, upstream outage — denies.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class EvidenceAccessPolicy {

    /** Logger of the refused reads, so a fail-closed denial is never silent. */
    private static final Logger LOG = LoggerFactory.getLogger(EvidenceAccessPolicy.class);

    /** Authority of a professor, as the gateway identity filter grants it. */
    private static final String ROLE_PROFESSOR = "ROLE_PROFESSOR";

    /** Shared course access of the teacher-facing reads. */
    private final TeachingCourseAccessPolicy teachingAccess;

    /** Organization ownership for evidence resources. */
    private OrganizationAccess organizationAccess;

    /** Rollout mode; standalone policy tests retain the legacy rule. */
    private AuthzProperties authzProperties = new AuthzProperties();

    /**
     * Uses the same rollout mode as the endpoint permission gate.
     * @param properties authorization rollout settings
     */
    @Autowired
    public void setAuthzProperties(AuthzProperties properties) {
        this.authzProperties = properties;
    }

    /**
     * Creates the policy.
     * @param teachingCourseAccess shared course access of the teacher-facing reads
     */
    public EvidenceAccessPolicy(TeachingCourseAccessPolicy teachingCourseAccess) {
        this.teachingAccess = teachingCourseAccess;
    }

    /**
     * Wires organization checks for teacher-facing evidence reads.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Uses the generic organization-safe response for an absent tenant resource.
     * @param legacyNotFound existing not-found exception
     * @return the generic or legacy not-found exception
     */
    public RuntimeException missingResource(RuntimeException legacyNotFound) {
        return organizationAccess == null ? legacyNotFound : organizationAccess.missingResource(legacyNotFound);
    }

    /**
     * Tells whether the caller may read the evidence of an attempt.
     *
     * @param callerId the caller identifier from the gateway
     * @param callerRoles the caller authorities, {@code ROLE_*} form
     * @param attempt the attempt
     * @return true only for an authorized reader
     */
    public boolean canReadEvidence(String callerId, Set<String> callerRoles, AttemptEntity attempt) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        boolean allowed = (authzProperties.getMode() == AuthzProperties.Mode.ON
                || callerRoles.contains(ROLE_PROFESSOR))
                && teachingAccess.isActiveTeacherOf(callerId, attempt.getCourseCohortId());
        if (!allowed) {
            LOG.warn("Evidence access refused: caller {} is not an assigned teacher of attempt {}",
                    callerId, attempt.getId());
        }
        return allowed;
    }
}
