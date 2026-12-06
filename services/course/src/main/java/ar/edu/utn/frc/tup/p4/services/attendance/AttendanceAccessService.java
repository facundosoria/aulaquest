package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.ArchivedCohortGuard;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Authorization of the attendance module, built on the cohort membership the
 * rest of the service already uses: the teaching staff reads, GESTOR and
 * PROFESSOR write, and an archived cohort rejects every write.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class AttendanceAccessService {

    /** Message of the 404 returned for an unknown class. */
    private static final String CLASS_NOT_FOUND = "Class not found";

    /** Resolves the authenticated user's membership in a cohort. */
    private final CohortMembershipResolver membershipResolver;

    /** Rejects writes on archived cohorts. */
    private final ArchivedCohortGuard archivedCohortGuard;

    /** Persistence of classes. */
    private final ClassSessionRepository classSessionRepository;

    /** Authenticated user supplier. */
    private final CurrentUserProvider currentUserProvider;

    /** Roster checks for the student flow. */
    private final CohortParticipantRepository participantRepository;

    /**
     * Creates the access service.
     *
     * @param resolver authenticated membership resolver
     * @param guard rejects writes on archived cohorts
     * @param classes persistence of classes
     * @param userProvider authenticated user supplier
     * @param participants roster checks for the student flow
     */
    public AttendanceAccessService(CohortMembershipResolver resolver,
                                   ArchivedCohortGuard guard,
                                   ClassSessionRepository classes,
                                   CurrentUserProvider userProvider,
                                   CohortParticipantRepository participants) {
        this.membershipResolver = resolver;
        this.archivedCohortGuard = guard;
        this.classSessionRepository = classes;
        this.currentUserProvider = userProvider;
        this.participantRepository = participants;
    }

    /**
     * Requires teaching staff of the cohort (any staff role may read).
     *
     * @param courseCohortId Course Cohort identifier
     * @return the membership of the authenticated user
     */
    public CohortMembership requireRead(UUID courseCohortId) {
        CohortMembership membership = membershipResolver.getMembership(courseCohortId);
        if (membership.getRole() == CohortMembershipRole.STUDENT || !membership.isCanRead()) {
            throw forbidden();
        }
        return membership;
    }

    /**
     * Requires teaching staff of the cohort, or a student enabled in its attendance.
     *
     * @param courseCohortId Course Cohort identifier
     */
    public void requireReadOrStudent(UUID courseCohortId) {
        CohortMembership membership = membershipResolver.getMembership(courseCohortId);
        if (membership.getRole() == CohortMembershipRole.STUDENT) {
            requireEnrolledStudent(courseCohortId, currentUserId());
        } else if (!membership.isCanRead()) {
            throw forbidden();
        }
    }

    /**
     * Requires a staff role that may write and a cohort that is not archived.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the membership of the authenticated user
     */
    public CohortMembership requireWrite(UUID courseCohortId) {
        CohortMembership membership = requireRead(courseCohortId);
        if (!membership.isCanWrite()) {
            throw forbidden();
        }
        archivedCohortGuard.assertNotArchived(courseCohortId);
        return membership;
    }

    /**
     * Loads a class after checking the user may read its cohort.
     *
     * @param classId class identifier
     * @return the class
     */
    public ClassSession loadForRead(UUID classId) {
        ClassSession session = find(classId);
        requireRead(session.getCourseCohortId());
        return session;
    }

    /**
     * Loads a class after checking the user may write in its cohort.
     *
     * @param classId class identifier
     * @return the class
     */
    public ClassSession loadForWrite(UUID classId) {
        ClassSession session = find(classId);
        requireWrite(session.getCourseCohortId());
        return session;
    }

    /**
     * Requires a student enabled in the course and a cohort that is not archived: for what a
     * student registers.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId student user identifier
     */
    public void requireEnabledStudent(UUID courseCohortId, UUID studentId) {
        archivedCohortGuard.assertNotArchived(courseCohortId);
        requireEnrolledStudent(courseCohortId, studentId);
    }

    /**
     * Requires a student enabled in the course, archived or not: for what a student only reads.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId student user identifier
     */
    public void requireEnrolledStudent(UUID courseCohortId, UUID studentId) {
        if (!participantRepository.existsAttendanceStudent(courseCohortId, studentId)) {
            throw new AttendanceRuleException(HttpStatus.FORBIDDEN, "NOT_IN_ROSTER",
                    "The student is not enabled in this course");
        }
    }

    /**
     * Identifier of the authenticated user.
     *
     * @return the user id
     */
    public UUID currentUserId() {
        return currentUserProvider.getUserId();
    }

    private ClassSession find(UUID classId) {
        return classSessionRepository.findById(classId)
                .filter(ClassSession::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CLASS_NOT_FOUND));
    }

    private ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
    }
}
