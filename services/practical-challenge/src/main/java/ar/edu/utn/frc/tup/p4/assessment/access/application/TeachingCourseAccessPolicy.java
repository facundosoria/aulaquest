package ar.edu.utn.frc.tup.p4.assessment.access.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;

import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Confirms that a caller holds an active teaching assignment in a course
 * cohort (TML-021, issue #76). It is the single check the teacher-facing
 * reads of student data share: the evidence read model, the correction
 * read and the evaluation. Every unconfirmed answer denies, and an
 * upstream outage is never a permission.
 */
@Component
public class TeachingCourseAccessPolicy {

    /**
     * Teaching roles that grant access to the attempt's data in this increment.
     */
    private static final Set<TeachingMembershipPort.TeachingRole> TEACHING_ROLES =
            Set.of(TeachingMembershipPort.TeachingRole.PROFESSOR,
                    TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);

    /**
     * Teaching roles that may modify teacher-authored content.
     */
    private static final Set<TeachingMembershipPort.TeachingRole> WRITING_ROLES =
            Set.of(TeachingMembershipPort.TeachingRole.PROFESSOR);

    /**
     * Authoritative course source of teaching assignments (T02).
     */
    private final TeachingMembershipPort teachingMembership;

    /**
     * Creates the policy.
     * @param teachingMembershipPort the authoritative course source
     */
    public TeachingCourseAccessPolicy(TeachingMembershipPort teachingMembershipPort) {
        this.teachingMembership = teachingMembershipPort;
    }

    /**
     * Tells whether the caller is an active teacher of the cohort. A blank
     * caller or cohort, an inactive assignment, an unknown role, the uniform
     * not-found of the course source and an upstream outage all deny.
     * @param callerId the caller identifier validated by the gateway
     * @param courseCohortId the cohort retained by the attempt
     * @return {@code true} only when the teaching assignment is confirmed
     */
    public boolean isActiveTeacherOf(String callerId, String courseCohortId) {
        return hasRoleIn(callerId, courseCohortId, TEACHING_ROLES);
    }

    /**
     * Tells whether the caller may modify teacher-authored content. Read-only
     * professors are denied even when they belong to the course.
     * @param callerId the caller identifier validated by the gateway
     * @param courseCohortId the cohort retained by the attempt
     * @return {@code true} only for an active writing role
     */
    public boolean isActiveWriterOf(String callerId, String courseCohortId) {
        return hasRoleIn(callerId, courseCohortId, WRITING_ROLES);
    }

    private boolean hasRoleIn(String callerId, String courseCohortId,
            Set<TeachingMembershipPort.TeachingRole> roles) {
        if (blank(callerId) || blank(courseCohortId)) {
            return false;
        }
        return teachingMembership.teachingMembershipOf(courseCohortId, callerId)
                .filter(membership -> roles.contains(membership.role()))
                .isPresent();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
