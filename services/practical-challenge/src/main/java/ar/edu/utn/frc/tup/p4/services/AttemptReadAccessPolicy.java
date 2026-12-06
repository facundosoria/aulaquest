package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The single read policy of an attempt: the student who owns it, an assigned
 * teacher of its course, or another microservice. Every endpoint that reads an
 * attempt goes through here, so the rule cannot drift between them and a future
 * change (for example admitting another staff role) happens once.
 *
 * <p>It takes an already loaded attempt and does not touch the database, so each
 * caller decides where the load and the mapping happen: the attempt detail loads
 * the attempt in its own transaction and authorizes after that transaction
 * closes, because confirming a teaching assignment calls the course source over
 * HTTP.
 *
 * <p>A professor is denied when the assignment is not confirmed, and an attempt
 * whose retained cohort is missing is denied for every professor: an
 * unconfirmed assignment is never a permission.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptReadAccessPolicy {

    /** Records the denials an operator has to be able to see. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptReadAccessPolicy.class);

    /** Confirms that a professor caller teaches the attempt's course. */
    private final TeachingCourseAccessPolicy teachingAccess;

    /** Organization ownership for attempt reads. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires tenant ownership checks for read policies.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * What a student who is not the owner is told. The endpoints answer
     * differently on purpose, so the choice is explicit at each call site
     * instead of hidden in a second copy of the rule.
     */
    public enum NonOwnerAnswer {

        /**
         * Not found, the same answer an unknown attempt gets: a student cannot
         * tell an attempt that exists from one that does not.
         */
        NOT_FOUND,

        /**
         * Access denied: the attempt detail follows the issue's criterion, which
         * asks for a denial, and accepts that a student can tell an existing
         * attempt from an unknown one.
         */
        ACCESS_DENIED
    }

    /**
     * Authorizes a read of an attempt or refuses it.
     * @param attempt the attempt being read
     * @param callerId the caller id
     * @param student whether the caller is limited to their own attempts
     * @param serviceCaller whether the caller is another microservice, never ownership-restricted
     * @param nonOwnerAnswer what a student who is not the owner is told
     * @throws AttemptNotFoundException if a student asks for an attempt that is not theirs and
     *         {@code nonOwnerAnswer} is {@link NonOwnerAnswer#NOT_FOUND}
     * @throws AssessmentAccessDeniedException if a student asks for an attempt that is not theirs
     *         and {@code nonOwnerAnswer} is {@link NonOwnerAnswer#ACCESS_DENIED}, or if a
     *         professor is not an assigned teacher of the attempt's course
     */
    public void authorize(AttemptEntity attempt, String callerId, boolean student, boolean serviceCaller,
            NonOwnerAnswer nonOwnerAnswer) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        if (student && !AttemptOwnership.isOwner(attempt, callerId)) {
            if (nonOwnerAnswer == NonOwnerAnswer.ACCESS_DENIED) {
                throw new AssessmentAccessDeniedException();
            }
            throw new AttemptNotFoundException(attempt.getId());
        }
        // A service caller is not checked for ownership: CallerRoles grants the MS role and the
        // STUDENT role from mutually exclusive identity types, so the check above never applies to it.
        if (!student && !serviceCaller && !AttemptOwnership.isOwner(attempt, callerId)) {
            requireTeachingAssignment(attempt, callerId);
        }
    }

    /**
     * Authorizes the teacher of a review exchange. The exchange is a public request, so it has no
     * gateway organization headers; the signed review ticket already binds the teacher and the
     * attempt, and this keeps the teaching-assignment check without the request-scoped tenant guard.
     * @param attempt the attempt being reviewed
     * @param callerId the teacher of the review session
     */
    public void authorizeReview(AttemptEntity attempt, String callerId) {
        requireTeachingAssignment(attempt, callerId);
    }

    /**
     * Authorizes a teacher-only operation; owning the attempt never replaces teaching membership.
     * @param attempt the attempt being changed
     * @param callerId the authenticated caller
     */
    public void authorizeAssignedTeacher(AttemptEntity attempt, String callerId) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        requireTeachingAssignment(attempt, callerId);
    }

    /**
     * Authorizes a teacher read, allowing the challenge creator only when the attempt has no course cohort.
     * Organization ownership is checked for both paths.
     * @param attempt the attempt being read
     * @param callerId the caller id
     * @param challengeCreatorId the creator of the practical challenge
     * @throws AssessmentAccessDeniedException if the caller is neither an assigned teacher nor the
     *         creator of an uncohorted challenge
     */
    public void authorizeTeacherOrUncohortedChallengeCreator(AttemptEntity attempt, String callerId,
            String challengeCreatorId) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        String cohortId = attempt.getCourseCohortId();
        if (cohortId == null || cohortId.isBlank()) {
            if (callerId != null && callerId.equals(challengeCreatorId)) {
                return;
            }
            throw new AssessmentAccessDeniedException();
        }
        requireTeachingAssignment(attempt, callerId);
    }

    private void requireTeachingAssignment(AttemptEntity attempt, String callerId) {
        if (!teachingAccess.isActiveTeacherOf(callerId, attempt.getCourseCohortId())) {
            // The actor stays at WARN because it is what an operator acts on. The attempt id is the
            // resource the caller may be guessing, so it only reaches DEBUG: a caller probing ids
            // must not fill the log with the identifiers they are probing for.
            LOGGER.warn("Attempt read refused: caller {} is not an assigned teacher", callerId);
            LOGGER.debug("Attempt read refused: caller {} is not an assigned teacher of attempt {}",
                    callerId, attempt.getId());
            throw new AssessmentAccessDeniedException();
        }
    }

    /**
     * Confirms teaching membership once for a cohort before reading its attempts.
     * @param callerId the professor identifier
     * @param cohortId the candidate cohort identifier
     * @return whether the caller is an active teacher of that cohort
     */
    public boolean isAssignedTeacher(String callerId, String cohortId) {
        return teachingAccess.isActiveTeacherOf(callerId, cohortId);
    }

    /**
     * Uses the shared organization 404 for an attempt missing from a multi-org request.
     * @param legacyNotFound existing not-found exception
     * @return the organization-safe or legacy not-found exception
     */
    public RuntimeException missingAttempt(RuntimeException legacyNotFound) {
        return organizationAccess == null ? legacyNotFound : organizationAccess.missingResource(legacyNotFound);
    }
}
