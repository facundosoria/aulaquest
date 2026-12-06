package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.attempts.service.experience.ExperienceRows;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptOutcomeViews;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationConfirmationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationRejectionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ExperienceBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.RetryPenaltyResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStreaksResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentCorrectionReleaseResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.RewardSuppressionReason;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Retrieves the result of a single attempt for an authenticated user (G09-HU29).
 *
 * <p>Access rules:
 * <ul>
 *   <li>Student: must own the attempt.</li>
 *   <li>Professor: must be assigned to the attempt's course.</li>
 *   <li>Admin: unrestricted access.</li>
 *   <li>Service (ROLE_MS): restricted to theoretical challenge attempts.</li>
 * </ul>
 * When correction is still pending, score, verdict, coins and experience are omitted.
 * Students cannot see preliminary results while manual grading is pending or before
 * the challenge closes when results_visibility is AFTER_CLOSE (G09-HU45).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptQueryService {

    /** Logs downstream failures that withhold theoretical corrections. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptQueryService.class);

    /** Default theoretical deadline fallback when configuration properties are missing. */
    private static final long DEFAULT_THEORETICAL_DEADLINE_HOURS = 72L;

    /** Attempt persistence. */
    private final AttemptRepository attemptRepository;
    /** Correction result persistence. */
    private final AttemptResultRepository attemptResultRepository;
    /** Stored rubric breakdown of the practical correction. */
    private final AttemptCriterionScoreRepository criterionScores;
    /** Professor-course assignment validation. */
    @Qualifier("readCourseAccessClient")
    private final CourseAccessClient courseAccessClient;
    /** Application zone for correction deadlines and visibility checks. */
    private final Clock clock;
    /** Challenge repository for type and existence validation. */
    private final ChallengeRepository challengeRepository;
    /** Expiration duration settings for deadline calculation. */
    private final AttemptExpirationProperties expirationProperties;
    /** Challenge version persistence for results visibility rules. */
    private final ChallengeVersionRepository challengeVersionRepository;
    /** Scale, threshold and experience maximum of the pinned version. */
    private final AttemptAcademicFrameQuery academicFrame;
    /** Current Roadmap window for a theoretical correction released at node close. */
    private final RoadmapChallengeWindowClient roadmapWindow;
    /** Rectification summary of the result; absent in slices without it. */
    private GradeRevisionQueries revisionQueries;

    /** Frozen experience breakdown of the result; absent in slices without it. */
    private AttemptExperienceBreakdownStore experienceBreakdowns;
    /** Retry penalty explanation; absent in slices without it. */
    private AttemptRetryPenaltyView retryPenalties;

    /** Accounting settlement confirmations, read only for a technically cancelled attempt. */
    private AttemptLiquidationConfirmationRepository liquidationConfirmations;

    /** Accounting rejections, read only for a technically cancelled attempt. */
    private AttemptLiquidationRejectionRepository liquidationRejections;

    /** Streak snapshot read; absent in slices without it. */
    private StreakService streakService;

    /** Accounting liquidation outcomes of the attempt; absent in slices without progress. */
    private AttemptOutcomeViews outcomeViews;

    /** Injects the optional experience breakdown read; a setter keeps existing constructions unchanged.
     * @param breakdowns stored breakdown reads
     */
    @Autowired(required = false)
    public void setExperienceBreakdowns(AttemptExperienceBreakdownStore breakdowns) {
        experienceBreakdowns = breakdowns;
    }

    /** Injects the optional retry penalty explanation; a setter keeps existing constructions unchanged.
     * @param view retry penalty block builder
     */
    @Autowired(required = false)
    public void setRetryPenalties(AttemptRetryPenaltyView view) {
        retryPenalties = view;
    }

    /** Injects the optional rectification summary; a setter keeps existing constructions unchanged.
     * @param queries grade revision reads
     */
    @Autowired(required = false)
    public void setRevisionQueries(GradeRevisionQueries queries) {
        revisionQueries = queries;
    }

    /** Injects the optional liquidation outcome read; a setter keeps existing constructions unchanged.
     * @param views Accounting confirmation and rejection reads
     */
    @Autowired(required = false)
    public void setOutcomeViews(AttemptOutcomeViews views) {
        outcomeViews = views;
    }

    /** Injects the optional streak snapshot read; a setter keeps existing constructions unchanged.
     * @param streaks streak evaluator and reader
     */
    @Autowired(required = false)
    public void setStreakService(StreakService streaks) {
        streakService = streaks;
    }

    /** Injects the optional Accounting confirmation read.
     * @param confirmations Accounting settlement confirmations
     */
    @Autowired(required = false)
    public void setLiquidationConfirmations(AttemptLiquidationConfirmationRepository confirmations) {
        liquidationConfirmations = confirmations;
    }

    /** Injects the optional Accounting rejection read.
     * @param rejections Accounting closure rejections
     */
    @Autowired(required = false)
    public void setLiquidationRejections(AttemptLiquidationRejectionRepository rejections) {
        liquidationRejections = rejections;
    }



    /**
     * Backward-compatible overload for existing human-user caller paths.
     *
     * @param challengeId challenge from the request URL
     * @param attemptId attempt to consult
     * @param callerId authenticated user identifier
     * @param callerOrganization organization of the user
     * @param isStudent true when the caller has the STUDENT role
     * @param requiresCourseAccess whether this person must have a teaching assignment
     * @return attempt result, with correction fields null when still pending or masked
     */
    @Transactional(readOnly = true)
    public AttemptResultResponse getResult(
            UUID challengeId,
            UUID attemptId,
            UUID callerId,
            UUID callerOrganization,
            boolean isStudent,
            boolean requiresCourseAccess) {
        return getResult(challengeId, attemptId, callerId, callerOrganization, isStudent, requiresCourseAccess, false);
    }

    /**
     * Returns the result of one attempt, allowing service callers for theoretical challenges.
     *
     * @param challengeId challenge from the request URL
     * @param attemptId attempt to consult
     * @param callerId authenticated user identifier (null for service tokens)
     * @param callerOrganization authenticated organization, including service callers
     * @param isStudent true when the caller has the STUDENT role
     * @param requiresCourseAccess whether this person must have a teaching assignment
     * @param isService true when the caller authenticated via a service token
     * @return attempt result, with correction fields null when still pending or masked
     */
    @Transactional(readOnly = true)
    public AttemptResultResponse getResult(
            UUID challengeId,
            UUID attemptId,
            UUID callerId,
            UUID callerOrganization,
            boolean isStudent,
            boolean requiresCourseAccess,
            boolean isService) {
        AttemptEntity attempt = requireAttempt(challengeId, attemptId, callerOrganization);
        ChallengeEntity challenge = requireChallenge(challengeId, attemptId);
        if (isService) {
            requireTheoreticalChallenge(challenge);
        }
        if (isStudent && !Objects.equals(callerId, attempt.getStudentId())) {
            throw new AttemptOwnershipException();
        }
        if (requiresCourseAccess && !courseAccessClient.belongsToProfessor(
                callerId, attempt.getCourseId(), attempt.getOrganizationId())) {
            throw new CourseAccessDeniedException(
                    "Professor " + callerId + " is not assigned to course " + attempt.getCourseId());
        }

        Optional<AttemptResultEntity> result = attemptResultRepository.findByAttemptId(attemptId);
        ChallengeVersionEntity version = pinnedVersion(attempt);
        boolean maskResults = isStudent && studentResultsHidden(attempt, version);
        AttemptResultEntity storedResult = result.orElse(null);
        List<AttemptCriterionResponse> criteria = isResultVisible(storedResult, maskResults)
                ? criteriaOf(attemptId) : List.of();
        Instant correctionDeadline = calculateCorrectionDeadline(attempt, challenge);
        return toResponse(attempt, storedResult, maskResults, correctionDeadline, criteria,
                version == null ? null : academicFrame.of(attempt, version),
                new Pinned(version, challenge.isIdeTutorial()));
    }

    /** Applies the challenge's current theoretical release policy to the current stored result.
     * The policy comes from the challenge's current version, so a teacher's change also applies to attempts
     * already made; the exam and visibility embargoes still come from the version the attempt pinned.
     * @param challengeId challenge from the request URL
     * @param attemptId attempt to consult
     * @param callerOrganization organization asserted by the service token
     * @return the attempt identity and its correction release decision
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public StudentCorrectionReleaseResponse getStudentCorrectionRelease(
            UUID challengeId, UUID attemptId, UUID callerOrganization) {
        AttemptEntity attempt = requireAttempt(challengeId, attemptId, callerOrganization);
        ChallengeEntity challenge = requireChallenge(challengeId, attemptId);
        requireTheoreticalChallenge(challenge);
        ChallengeVersionEntity version = pinnedVersion(attempt);
        CorrectionRelease release = currentRelease(challenge);
        boolean visible = correctionVisible(attempt, version, release);
        return new StudentCorrectionReleaseResponse(attempt.getId(), attempt.getChallengeId(), release, visible);
    }

    /** Reads the release policy of the challenge's current version.
     * @param challenge theoretical challenge of the attempt
     * @return the current policy, or ON_PASS when the version has none or cannot be found
     */
    private CorrectionRelease currentRelease(ChallengeEntity challenge) {
        if (challenge.getCurrentVersion() == null) {
            return CorrectionRelease.ON_PASS;
        }
        return challengeVersionRepository
                .findByChallengeIdAndVersionNumber(challenge.getId(), challenge.getCurrentVersion())
                .map(ChallengeVersionEntity::getCorrectionRelease)
                .orElse(CorrectionRelease.ON_PASS);
    }

    private boolean correctionVisible(AttemptEntity attempt, ChallengeVersionEntity version, CorrectionRelease release) {
        if (release == CorrectionRelease.NEVER || attempt.getClosureReason() != null
                || studentResultsHidden(attempt, version)) {
            return false;
        }
        AcademicResultStatus status = attemptResultRepository.findByAttemptId(attempt.getId())
                .map(AttemptResultEntity::getStatus).orElse(AcademicResultStatus.PENDING);
        return switch (release) {
            case ON_PASS -> status == AcademicResultStatus.PASSED;
            case AFTER_NODE_CLOSE -> (status == AcademicResultStatus.PASSED || status == AcademicResultStatus.FAILED)
                    && nodeClosed(attempt);
            case NEVER -> false;
        };
    }

    private boolean nodeClosed(AttemptEntity attempt) {
        if (attempt.getCourseId() == null || attempt.getNodeId() == null) {
            return false;
        }
        RoadmapChallengeWindow window;
        try {
            window = roadmapWindow.window(attempt.getCourseId(), attempt.getChallengeId(), attempt.getNodeId());
        } catch (RuntimeException failure) {
            LOGGER.warn("ROADMAP_CORRECTION_WINDOW_UNAVAILABLE attemptId={}", attempt.getId(), failure);
            return false;
        }
        if (window == null || window.until() == null) {
            return false;
        }
        Instant now = clock.instant();
        return !now.isBefore(window.until().toInstant())
                && (attempt.getEffectiveClosesAt() == null
                        || !now.isBefore(attempt.getEffectiveClosesAt().atZone(clock.getZone()).toInstant()));
    }

    private AttemptEntity requireAttempt(UUID challengeId, UUID attemptId, UUID organization) {
        return attemptRepository.findById(attemptId)
                .filter(attempt -> organization != null && attempt.belongsTo(organization))
                .filter(attempt -> Objects.equals(challengeId, attempt.getChallengeId()))
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
    }

    private ChallengeEntity requireChallenge(UUID challengeId, UUID attemptId) {
        return challengeRepository.findById(challengeId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
    }

    private static void requireTheoreticalChallenge(ChallengeEntity challenge) {
        if (challenge.getType() != ChallengeType.THEORETICAL) {
            throw new CourseAccessDeniedException("Service tokens may only query theoretical challenge attempts");
        }
    }

    /** Loads the immutable version the attempt pinned.
     * @param attempt attempt being read
     * @return the pinned version, or null when the attempt has none or it no longer exists
     */
    private ChallengeVersionEntity pinnedVersion(AttemptEntity attempt) {
        if (attempt.getChallengeVersionId() == null) {
            return null;
        }
        return challengeVersionRepository.findById(attempt.getChallengeVersionId()).orElse(null);
    }

    /** Whether the stored academic result is visible to the caller.
     * The score, the verdict, the coins, the experience and the rubric breakdown share this rule.
     * @param result stored academic result, null while the attempt has none
     * @param maskResults whether the visibility rules hide the result from this caller
     * @return true when the academic result and its breakdown are exposed
     */
    private static boolean isResultVisible(AttemptResultEntity result, boolean maskResults) {
        return result != null && !maskResults;
    }

    /** Loads the rubric breakdown that set the result, ordered by criterion identifier.
     * @param attemptId attempt whose result is being read
     * @return the stored criteria, or an empty list when the attempt has none
     */
    private List<AttemptCriterionResponse> criteriaOf(UUID attemptId) {
        return criterionScores.findByAttemptIdOrderByCriterionId(attemptId).stream()
                .map(AttemptQueryService::toCriterion)
                .toList();
    }

    private static AttemptCriterionResponse toCriterion(AttemptCriterionScoreEntity stored) {
        return new AttemptCriterionResponse(stored.getCriterionId(), stored.getLabel(), stored.getDescription(),
                stored.getSource(), stored.getWeight(), appliedWeight(stored),
                Boolean.TRUE.equals(stored.getNotApplicable()), stored.getMinimum(), stored.getMinimumMet(),
                stored.getScore(), stored.getContribution(), stored.getFeedback(),
                stored.getScoringGuidance(), stored.getFeedbackLanguage());
    }

    /** Weight the stored criterion carried in the grade.
     * An excluded criterion without an explicit effective weight carries no weight.
     * @param stored persisted criterion
     * @return the explicit effective weight, zero when excluded, or the configured weight
     */
    private static BigDecimal appliedWeight(AttemptCriterionScoreEntity stored) {
        if (stored.getEffectiveWeight() != null) {
            return stored.getEffectiveWeight();
        }
        return Boolean.TRUE.equals(stored.getNotApplicable()) ? BigDecimal.ZERO : stored.getWeight();
    }

    private boolean studentResultsHidden(AttemptEntity attempt, ChallengeVersionEntity version) {
        return attempt.getStatus() == AttemptStatus.PENDING_MANUAL
                || NodeParameterRules.resultsHidden(attempt, version, clock);
    }

    private Instant calculateCorrectionDeadline(AttemptEntity attempt, ChallengeEntity challenge) {
        if (attempt.getStatus() == AttemptStatus.SUBMITTED
                && challenge.getType() == ChallengeType.THEORETICAL
                && attempt.getSubmittedAt() != null) {
            Duration deadline = expirationProperties != null
                    ? expirationProperties.getTheoreticalDeadline(attempt.getOrganizationId())
                    : Duration.ofHours(DEFAULT_THEORETICAL_DEADLINE_HOURS);
            ZoneId zone = clock != null ? clock.getZone() : ZoneId.systemDefault();
            return attempt.getSubmittedAt()
                    .atZone(zone)
                    .toInstant()
                    .plus(deadline);
        }
        return null;
    }

    private AttemptResultResponse toResponse(
            AttemptEntity attempt,
            AttemptResultEntity result,
            boolean maskResults,
            Instant correctionDeadline,
            List<AttemptCriterionResponse> criteria,
            AttemptAcademicFrameQuery.Frame frame,
            Pinned pinned) {
        ChallengeVersionEntity version = pinned.version();
        boolean showAcademicResults = isResultVisible(result, maskResults);
        BigDecimal score = showAcademicResults ? result.getScore() : null;
        AttemptRectificationSummaryResponse rectification = showAcademicResults && revisionQueries != null
                ? revisionQueries.summary(attempt.getId()) : null;
        return new AttemptResultResponse(
                attempt.getId(),
                attempt.getChallengeId(),
                attempt.getStudentId(),
                attempt.getCourseId(),
                attempt.getAttemptNumber(),
                attempt.getCategory(),
                attempt.getStatus(),
                attempt.getStartedAt(),
                attempt.getSubmittedAt(),
                attempt.getCompletedAt(),
                attempt.getResolutionDurationSeconds(),
                score,
                showAcademicResults ? result.getStatus() : null,
                showAcademicResults ? attempt.getCoins() : null,
                showAcademicResults ? attempt.getExperience() : null,
                frame == null ? null : frame.maxExperience(),
                frame == null ? null : frame.approvalThreshold(),
                frame == null ? null : frame.maxScore(),
                frame == null ? null : frame.thresholdInclusive(),
                showAcademicResults ? attempt.getRequiredMinimumsMet() : null,
                attempt.getClosureReason(),
                correctionDeadline,
                maskResults ? null : attempt.getCorrectionId(),
                countedScore(attempt, score),
                attempt.getNodeId(),
                rectification,
                criteria,
                showAcademicResults ? experienceBreakdownOf(attempt, criteria, rectification) : stakeOf(attempt),
                showAcademicResults ? streaksOf(attempt) : null,
                AttemptItemViews.reserved(attempt),
                consumedItems(attempt, result, maskResults).orElse(null),
                provisioningPhaseOf(attempt),
                timeLimitOf(attempt, version),
                AttemptItemViews.lifeAtStake(attempt),
                settlementOf(attempt),
                rejectionOf(attempt, maskResults),
                suppressionReasonOf(attempt, showAcademicResults, pinned.ideTutorial()),
                attempt.getWorkspacePreparationError(),
                attempt.getWorkspacePreparationHttpStatus());
    }

    /**
     * What the attempt was pinned to.
     * @param version pinned version, null when the attempt has none
     * @param ideTutorial whether the challenge is the IDE tutorial
     */
    private record Pinned(ChallengeVersionEntity version, boolean ideTutorial) {
    }

    // Hidden like the verdict: it would reveal the approval.
    private static RewardSuppressionReason suppressionReasonOf(AttemptEntity attempt,
            boolean showAcademicResults, boolean ideTutorial) {
        if (!showAcademicResults || !attempt.isRewardsSuppressed()) {
            return null;
        }
        // The tutorial is born suppressed: saying "already approved" would be wrong, the cause is being the tutorial.
        return ideTutorial ? RewardSuppressionReason.IDE_TUTORIAL : RewardSuppressionReason.ALREADY_APPROVED;
    }

    // The node timer is frozen on the attempt, so it still answers without a version (#491).
    private static Integer timeLimitOf(AttemptEntity attempt, ChallengeVersionEntity version) {
        if (version == null) {
            return attempt.getNodeTimeLimitMinutes();
        }
        return NodeParameterRules.timeLimitMinutes(version, attempt);
    }

    private AttemptLiquidationConfirmationResponse settlementOf(AttemptEntity attempt) {
        if (outcomeViews == null) {
            return null;
        }
        return outcomeViews.confirmationViews(List.of(attempt.getId())).get(attempt.getId());
    }

    // Hidden with the verdict: a rejection over the awarded coins only follows a pass (#491).
    private AttemptLiquidationRejectionResponse rejectionOf(AttemptEntity attempt, boolean maskResults) {
        if (maskResults || outcomeViews == null) {
            return null;
        }
        return outcomeViews.rejectionViews(List.of(attempt.getId())).get(attempt.getId());
    }

    // A spent shield reveals a failure, so the list is hidden while the verdict is (#476).
    private static Optional<List<UUID>> consumedItems(
            AttemptEntity attempt, AttemptResultEntity result, boolean maskResults) {
        if (maskResults) {
            return Optional.empty();
        }
        return Optional.of(AttemptItemViews.consumed(attempt, result == null ? null : result.getStatus()));
    }

    private AttemptProvisioningPhase provisioningPhaseOf(AttemptEntity attempt) {
        if (attempt.isReleaseReconciliationRequired()) {
            // A real Accounting release debt stays visible even on a staff annulment; hiding it
            // would leave a compensation the operators still owe silently unresolved.
            return AttemptProvisioningPhase.COMPENSATION_REJECTED;
        }
        AttemptProvisioningPhase compensation = compensationPhaseOf(attempt);
        return compensation != null ? compensation
                : AttemptProvisioningPhase.pendingOrActive(attempt.getStatus(), attempt.getCountsTowardBudget(),
                        attempt.getWorkspaceReadyAt(), attempt.getActivationStartedAt());
    }

    private AttemptProvisioningPhase compensationPhaseOf(AttemptEntity attempt) {
        if (attempt.getStatus() != AttemptStatus.FAILED
                || !Boolean.FALSE.equals(attempt.getCountsTowardBudget())
                || attempt.getClosureReason() == null
                || !"CANCELLED".equalsIgnoreCase(attempt.getClosureReason().trim())) {
            return null;
        }
        boolean confirmed = liquidationConfirmations != null
                && !liquidationConfirmations.findByAttemptIdOrderByReceivedAtDesc(attempt.getId()).isEmpty();
        boolean rejected = !confirmed && liquidationRejections != null
                && !liquidationRejections.findByAttemptIdOrderByReceivedAtDesc(attempt.getId()).isEmpty();
        return AttemptProvisioningPhase.compensation(
                new AttemptProvisioningPhase.CompensationFacts(attempt.getStatus(),
                        attempt.getCountsTowardBudget(), attempt.getCategory(), attempt.getClosureReason(),
                        new AttemptProvisioningPhase.CompensationSignals(
                                Boolean.TRUE.equals(attempt.getStaffAnnulled()),
                                attempt.getReservationRequestedAt() != null
                                        || attempt.getReservationConfirmedAt() != null,
                                confirmed, rejected)));
    }

    private AttemptStreaksResponse streaksOf(AttemptEntity attempt) {
        if (streakService == null) {
            return null;
        }
        return streakService.streaksOf(attempt).orElse(null);
    }

    // The breakdown shares the visibility rule of the score, coins and experience it explains.
    private ExperienceBreakdownResponse experienceBreakdownOf(AttemptEntity attempt,
            List<AttemptCriterionResponse> criteria,
            AttemptRectificationSummaryResponse rectification) {
        if (experienceBreakdowns == null || attempt.getExperience() == null) {
            return null;
        }
        return experienceBreakdowns.find(attempt.getId(), attempt.getExperience(), attempt.getCoins())
                .map(breakdown -> ExperienceBreakdownResponse.of(withCriterionRows(breakdown, criteria, rectification))
                        .withRetryPenalty(retryPenalties == null ? null : retryPenalties.of(attempt, breakdown)))
                .orElse(null);
    }

    // An open attempt already knows its frozen facts and policy, so it shows the penalty at stake. The stake
    // reveals no result: it is fixed before the student plays.
    private ExperienceBreakdownResponse stakeOf(AttemptEntity attempt) {
        if (retryPenalties == null || attempt.getCompletedAt() != null) {
            return null;
        }
        RetryPenaltyResponse stake = retryPenalties.of(attempt, null);
        return stake == null ? null
                : new ExperienceBreakdownResponse(0, null, List.of(), List.of(), stake);
    }

    // The award is frozen when the attempt closes, which can happen before the rubric criteria are
    // stored: the breakdown then explains the whole award with a single base row. When a rectification
    // carries its own applied breakdown, those shares take precedence over the original criteria.
    private static ExperienceBreakdown withCriterionRows(ExperienceBreakdown breakdown,
            List<AttemptCriterionResponse> criteria,
            AttemptRectificationSummaryResponse rectification) {
        if (breakdown.rows().size() != 1
                || !ExperienceBreakdown.BASE_ROW.equals(breakdown.rows().getFirst().rowId())) {
            return breakdown;
        }
        int baseXp = breakdown.rows().getFirst().xpAwarded().intValueExact();
        if (rectification != null && !rectification.criteria().isEmpty()) {
            List<ExperienceBreakdown.Row> rows =
                    AttemptExperienceBreakdowns.splitRectifiedRows(baseXp, rectification.criteria());
            if (rows.isEmpty() || ExperienceBreakdown.BASE_ROW.equals(rows.getFirst().rowId())) {
                return breakdown;
            }
            return new ExperienceBreakdown(breakdown.total(), breakdown.totalCoinsAwarded(), rows,
                    breakdown.modifiers());
        }
        if (criteria.isEmpty()) {
            return breakdown;
        }
        List<ExperienceBreakdown.CriterionShare> shares = criteria.stream()
                .map(criterion -> new ExperienceBreakdown.CriterionShare(
                        criterion.criterionId(), criterion.contribution()))
                .toList();
        List<ExperienceBreakdown.Row> rows = ExperienceRows.split(Xp.of(baseXp), shares);
        if (ExperienceBreakdown.BASE_ROW.equals(rows.getFirst().rowId())) {
            return breakdown;
        }
        return new ExperienceBreakdown(breakdown.total(), breakdown.totalCoinsAwarded(), rows,
                breakdown.modifiers());
    }

    // Same rule as the history's counted score: the visible raw score, and nothing for an
    // exceptional closure.
    private static BigDecimal countedScore(AttemptEntity attempt, BigDecimal score) {
        if (score == null || attempt.getClosureReason() != null) {
            return null;
        }
        return score;
    }
}
