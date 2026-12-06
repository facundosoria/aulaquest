package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOutsideWindowException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Orchestrates persistence transactions and remote opening calls.
 *
 * <p>{@code PMD.GodClass} is silenced here for the same reason as in its siblings
 * ({@code AccountingRejectionListener}, {@code PracticalProvisioningContinuation}): the class
 * coordinates nine collaborators, and the split that would really fix the metric — content
 * readiness out to its owner — moves four tests and belongs to its own change, not to a fix that
 * only adds a retryable pending state. Tracked as follow-up work on the pull request.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptOpeningService {
    /** Short attempt persistence operations. */
    private final AttemptOpeningTransactions transactions;
    /** Roadmap and content-service operations. */
    private final AttemptOpeningOperations operations;
    /** Challenge content receipt owner. */
    private final ContentConfirmation content;
    /** Captures the immutable reward parameters for new attempts. */
    private final RewardSnapshotCapture snapshots;
    /** Resumes and activates persisted provisioning attempts. */
    private final AttemptResumption resumption;
    /** Same-transaction cancellation and closure outbox. */
    private final AttemptExceptionalClosure closure;
    /** Authoritative cohort Git configuration lookup. */
    private final CourseAccessClient courseAccess;

    /** Opt-in asynchronous opening settings. */
    private final AsyncProvisioningProperties asyncProvisioning;

    /** Starts or resumes the attempt described by the HTTP request.
     * @param studentId authenticated student
     * @param organizationId the student's organization; the challenge must belong to it
     * @param challengeId challenge from the path
     * @param request course, node, and attempt type
     * @return opened or resumed attempt
     */
    public AttemptResponse start(UUID studentId, UUID organizationId, UUID challengeId,
            AttemptStartRequest request) {
        transactions.requireSameOrganization(challengeId, organizationId);
        UUID nodeId = request.nodeId();
        if (nodeId == null) {
            throw ValidationException.required("Roadmap node is required", "nodeId");
        }
        Optional<AttemptEntity> active = transactions.findCurrent(
                studentId, challengeId, request.courseId());
        if (active.isPresent()) {
            return resumeOrCancel(active.get());
        }

        AttemptEligibility eligibility = operations.checkEligibility(
                studentId, request.courseId(), nodeId);
        if (!eligibility.eligible()) {
            Optional<AttemptEntity> concurrent = transactions.findActive(
                    organizationId, studentId, challengeId, request.courseId());
            if (concurrent.isPresent()) {
                return resumeOrCancel(concurrent.get());
            }
            // The gate also answers the date restriction: the node window is the single source
            // for the opening dates, so that denial keeps the same code as the window check below.
            if (eligibility.dateRestricted()) {
                throw new AttemptOutsideWindowException();
            }
            throw new StudentNotEligibleException(eligibility.reason());
        }
        Optional<ChallengeType> challengeType = transactions.existingChallengeType(challengeId);
        if (challengeType.filter(type -> type == ChallengeType.PRACTICAL).isPresent()
                && !courseAccess.hasGitOrganization(request.courseId(), organizationId)) {
            throw PracticalAuthoringEligibilityException.courseGitNotConfigured();
        }
        // Dates live on the Roadmap node, not on the challenge: the window is read on every
        // new opening and an unavailable window refuses it too, so an attempt never starts
        // without the dates Roadmap owns.
        AttemptAvailabilityWindow window = studentWindow(
                eligibility, operations.availabilityWindow(request.courseId(), challengeId, nodeId));
        OpeningOverrides overrides = eligibility.overrides().withWindow(window);
        // The gate also decides the attempt type (issue #323): the type the request
        // carries is only the fallback for a gate that reports none, so a client that
        // guessed during a timeout cannot open an attempt of the wrong type. The rules
        // that depend on the type therefore run against the effective type here, after
        // the gate answered, and never before it: the requested type decides nothing.
        // The LLM variant is the one exception, owned by the challenge (llm_allowed) and
        // further restricted by the cohort and the node AI policy the gate reports. Those AI
        // checks apply only to a requested LLM: an LLM the gate reports is the node lives
        // policy ("no lives"), and the AI tutor is still decided at provisioning.
        // An exam attempt counts as a normal attempt (it keeps the numbering, the retry
        // budget and the rewards of the NORMAL series) but never puts a life at stake:
        // the exam is graded, not lost. Because it cannot pay with a life, it is the only
        // attempt the retry budget still refuses (issue #449).
        boolean isExam = isExamAttempt(eligibility);
        // One cohort read per opening: the persisted snapshot also carries the PAR-13
        // ceiling the retry policy freezes when the attempt is saved, so the pre-check
        // below caps a node override with the same ceiling the save will use.
        RewardSnapshotCapture.CapturedParameters rewardSnapshot = snapshots.capture(request.courseId(), organizationId);
        ChallengeCategory category = transactions.requireOpeningRules(
                studentId, challengeId, request.courseId(), eligibility.attemptType(), request.attemptType(),
                overrides, new OpeningRuleContext(rewardSnapshot, isExam));
        if (asyncProvisioning.enabled()) {
            challengeType.filter(type -> type == ChallengeType.PRACTICAL)
                    .ifPresent(type -> operations.requireStudentGitEligibility(
                            studentId, request.courseId(), challengeId, organizationId));
        }
        challengeType.ifPresent(type -> prepareContent(challengeId, type, organizationId));
        AttemptEntity attempt;
        try {
            // The mandatory flag and the node parameters are server-to-server data from
            // the Roadmap gate; anything the student sends in the request body is ignored
            // (G09-HU39, issue #302).
            // The item choice is frozen in the same insert: a reservation that runs right
            // after the commit, such as the asynchronous practical sweep, already reads it.
            attempt = transactions.saveProvisioning(
                    new AttemptTarget(studentId, challengeId, request.courseId(), nodeId),
                    new AttemptOpeningKind(category, isExam, eligibility.attemptType() == AttemptType.LLM),
                    rewardSnapshot, overrides,
                    request.declinesItems());
        } catch (ActiveAttemptExistsException conflict) {
            Optional<AttemptEntity> concurrent = transactions.findActive(
                    organizationId, studentId, challengeId, request.courseId());
            if (concurrent.isEmpty()) {
                throw conflict;
            }
            attempt = concurrent.get();
        }
        return resumeOrCancel(attempt);
    }

    /** Resumes an attempt and closes its PROVISIONING row when Accounting definitively
     * refuses the reservation. Only a business rejection or a validated upstream problem
     * closes it: a retryable failure keeps the row pending, so the same identity is retried.
     * @param attempt attempt to resume
     * @return the opened or resumed attempt
     */
    private AttemptResponse resumeOrCancel(AttemptEntity attempt) {
        if (attempt.getStatus() == AttemptStatus.PROVISIONING
                && Boolean.FALSE.equals(attempt.getCountsTowardBudget())) {
            // The durable sweep owns this continuation; HTTP must not race it or wait on providers.
            return response(attempt);
        }
        try {
            return response(resumption.resume(attempt));
        } catch (AccountingReservationRejectedException rejected) {
            // The refusal applied nothing: settle and cancel in one locked transaction so the
            // abort reports an empty reservation instead of waiting for a resume.
            transactions.cancelRefusedProvisioning(attempt.getId(),
                    rejected.getCode() + ": " + rejected.getReason());
            throw rejected;
        } catch (AccountingReservationException failure) {
            if (failure.getStatus() == HttpStatus.BAD_GATEWAY) {
                cancelProvisioning(attempt, failure.getCode());
            }
            throw failure;
        } catch (PracticalAttemptProvisioningException failure) {
            if (attempt.getStatus() == AttemptStatus.PROVISIONING
                    && !failure.closesProvisioning()
                    && failure.getStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
                return response(attempt, AttemptProvisioningPhase.PREPARING_WORKSPACE);
            }
            throw failure;
        }
    }

    /** Closes a provisioning row that can no longer open, as the asynchronous continuation does.
     * @param attempt attempt the opening was resuming
     * @param detail cancellation detail
     */
    private void cancelProvisioning(AttemptEntity attempt, String detail) {
        if (attempt.getStatus() == AttemptStatus.PROVISIONING) {
            closure.closeProvisioningAsCancelled(attempt.getId(), detail);
        }
    }

    /**
     * Whether the opening is an exam. The gate is the only authority: a request that says EXAM
     * cannot turn a normal attempt into an exam, or the student would skip the life a normal
     * challenge stakes. A gate that reports neither of its two fields is not trusted either: the
     * opening fails closed and the attempt stakes its life as a regular one.
     * @param eligibility gate decision
     * @return true only when the gate reports an exam
     */
    static boolean isExamAttempt(AttemptEligibility eligibility) {
        // The gate can report the exam by its type, by the top-level flag or by the node
        // parameters (`custom_parameters.is_exam`, persisted as node_exam_mode).
        NodeCustomParameters parameters = eligibility.nodeParameters();
        return eligibility.attemptType() == AttemptType.EXAM
                || Boolean.TRUE.equals(eligibility.isExam())
                || (parameters != null && parameters.examMode());
    }

    private void prepareContent(UUID challengeId, ChallengeType type, UUID organizationId) {
        if (content.isConfirmed(challengeId)) {
            return;
        }
        if (type == ChallengeType.THEORETICAL) {
            prepareTheoretical(challengeId, organizationId);
        } else if (type == ChallengeType.PRACTICAL) {
            preparePractical(challengeId);
        }
    }

    private void prepareTheoretical(UUID challengeId, UUID organizationId) {
        if (!operations.theoreticalContentExists(challengeId, organizationId)) {
            return;
        }
        try {
            content.recordTheoreticalConfirmation(challengeId);
        } catch (DataIntegrityViolationException concurrent) {
            if (!content.isConfirmed(challengeId)) {
                throw concurrent;
            }
        }
    }

    private void preparePractical(UUID challengeId) {
        try {
            content.confirmPracticalIfAvailable(challengeId);
        } catch (DataIntegrityViolationException concurrent) {
            if (!content.isConfirmed(challengeId)) {
                throw concurrent;
            }
        }
    }

    /** Window the opening is validated against. A student exception with a closing instant replaces the
     * cohort closing for that student only (teacher reopening); the opening instant stays the cohort's:
     * the engine rejects an opening before the cohort
     * start even when the gate (Roadmap) reports the student eligible, a deliberate difference.
     * Without such an exception the cohort window is returned unchanged.
     * @param eligibility gate decision for this student and node
     * @param cohort window Roadmap resolved for the cohort
     * @return window that governs this student's opening
     */
    static AttemptAvailabilityWindow studentWindow(AttemptEligibility eligibility, AttemptAvailabilityWindow cohort) {
        Instant exceptionUntil = eligibility.studentExceptionUntil();
        if (exceptionUntil == null) {
            return cohort;
        }
        return new AttemptAvailabilityWindow(cohort == null ? null : cohort.from(), exceptionUntil);
    }

    private AttemptResponse response(AttemptEntity attempt) {
        return response(attempt, AttemptProvisioningPhase.pendingOrActive(attempt.getStatus(),
                attempt.getCountsTowardBudget(), attempt.getWorkspaceReadyAt(), attempt.getActivationStartedAt()));
    }

    private AttemptResponse response(AttemptEntity attempt, AttemptProvisioningPhase phase) {
        return new AttemptResponse(attempt.getId(), attempt.getChallengeId(), attempt.getChallengeVersionId(),
                attempt.getCourseCohortId(), attempt.getAttemptNumber(), attempt.getStatus(), attempt.getStartedAt(),
                attempt.getExpiresAt(), AttemptItemViews.reserved(attempt), phase);
    }
}
