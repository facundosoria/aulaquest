package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.FailedCriterionResponse;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringEvidenceProjection;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.completion.UnchangedSubmissionGrading;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.PublishedGrade;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Use case for reading the stored correction of an attempt. It checks that a
 * student only reads their own attempt and that a professor only reads attempts
 * of a course they teach, and shapes the answer so that nothing reserved leaves:
 * the evidence of the dimensions (which can hold findings and run metrics) is
 * never mapped, and the tests are not part of the correction.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class CorrectionQueryService {

    /**
     * Decimal places of a score, as the evaluation response gives them.
     */
    private static final int SCORE_SCALE = 2;

    /**
     * Sub-score of a dimension that found nothing, so its finding count is known to be zero.
     */
    private static final double FULL_SCORE = 100.0;

    /**
     * Stored attempts.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Stored corrections.
     */
    private final EngineCorrectionJpaRepository correctionRepository;

    /**
     * Stored dimensions of the corrections.
     */
    private final CorrectionDimensionJpaRepository dimensionRepository;

    /**
     * Maps the stored status to the one the evaluation endpoint answers.
     */
    private final EngineCorrectionMapper mapper;

    /**
     * Rebuilds the rubric each correction was scored with.
     */
    private final CorrectionRubricMapper rubricMapper;

    /**
     * Read policy of an attempt, shared with the attempt detail and the frozen
     * submission reader: the owner, an assigned teacher of its course, or a
     * service caller.
     */
    private final AttemptReadAccessPolicy accessPolicy;

    /** Availability policy shared with the frozen submission reader. */
    private final ar.edu.utn.frc.tup.p4.workspace.application.SubmissionReadPolicy submissionReadPolicy;

    /** Reads only durable published academic feedback, never a private teacher draft or inference payload. */
    private final LlmGradingFeedbackService gradingFeedback;

    /** Grade adjustments of the attempt. The Motor reads the revision it must use from the correction. */
    private final AttemptGradeAdjustmentService gradeAdjustments;

    /** Who may edit the challenge; the challenge version is shown only to those who may. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Static analyzers of the languages, used to explain a static dimension that does not apply. */
    private final StaticAnalyzerRegistry staticAnalyzers;

    /**
     * Finds the published LLM feedback when present; otherwise the newest finished
     * internal correction, falling back to the newest one in flight.
     * @param attemptId the attempt id
     * @param callerId the id of the authenticated caller
     * @param student whether the caller is limited to their own attempts
     * @param serviceCaller whether the caller is another microservice (Motor's backup
     *        recovery path for a lost {@code ChallengeCorrected} event): never ownership-restricted,
     *        and always receives {@code challengeVersionSha} like the challenge's own creator does
     * <p>A service caller reads the correction announced to the Motor as its first grade, so the
     * recovery of a lost {@code ChallengeCorrected} closes the attempt with the same grade a grade
     * adjustment starts from (Motor contract v0.3, sections 4.3 and 8.2), even when a newer final
     * correction exists.
     * <p>The grade revision and the final quality are filled only for a caller that is not a
     * student (the Motor or a professor).
     * @return the correction, without any test content
     * @throws AttemptNotFoundException if the attempt does not exist or is not the caller's
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException
     *         if a professor is not an assigned teacher of the attempt's course
     * @throws CorrectionNotFoundException if the attempt has no correction
     */
    @Transactional(readOnly = true)
    public CorrectionResponse findLatest(String attemptId, String callerId, boolean student, boolean serviceCaller) {
        AttemptEntity attempt = authorizedAttempt(attemptId, callerId, student, serviceCaller);
        CorrectionResponse response = serviceCaller
                ? gradeAdjustments.announced(attemptId).map(grade -> announcedResponse(attempt, grade, callerId))
                        .orElseGet(() -> currentResponse(attempt, callerId, false, true))
                : currentResponse(attempt, callerId, student, false);
        return student ? response : withGradeRevision(attemptId, response);
    }

    private CorrectionResponse currentResponse(AttemptEntity attempt, String callerId, boolean student,
            boolean serviceCaller) {
        return gradingFeedback.publishedForAttempt(attempt.getId())
                .map(value -> publishedResponse(attempt, value, callerId, student, serviceCaller))
                .orElseGet(() -> gradingFeedback.planPinned(attempt.getId())
                        ? planResponse(attempt, callerId, student, serviceCaller)
                        : toResponse(attempt, latest(attempt.getId()), callerId, serviceCaller, true, student));
    }

    /**
     * A plan-owned attempt reads its terminal outcome when one exists. A delivery that did not
     * compile is a deterministic zero decided before any criterion, so it is the student's real
     * result and not a pending component; without one the attempt is still being graded.
     * @param attempt the authorized attempt
     * @param callerId the authenticated caller
     * @param student whether the caller is limited to their own attempts
     * @param serviceCaller whether the caller is another microservice
     * @return the terminal compilation closure, or the pending plan answer
     */
    private CorrectionResponse planResponse(AttemptEntity attempt, String callerId, boolean student,
            boolean serviceCaller) {
        return compilationFailure(attempt.getId())
                .map(correction -> toResponse(attempt, correction, callerId, serviceCaller, true, student))
                .orElseGet(() -> pendingPlan(attempt));
    }

    private Optional<EngineCorrectionEntity> compilationFailure(String attemptId) {
        return correctionRepository.findFirstByAttemptIdAndStatusAndEvidenceOnlyFalseOrderByCreationDatetimeDesc(
                attemptId, EngineCorrectionStatus.NO_COMPILE);
    }

    /**
     * Answers the Motor with the correction announced as the first grade: that correction when it has a row,
     * otherwise the current answer carrying the announced status and grade. {@code NO_COMPILE} has no quality,
     * as in the event.
     * @param attempt the authorized attempt
     * @param grade the announced grade
     * @param callerId the service caller
     * @return the correction answer the Motor recovers the first grade from
     */
    private CorrectionResponse announcedResponse(AttemptEntity attempt, PublishedGrade grade, String callerId) {
        CorrectionResponse response = Optional.ofNullable(grade.correctionId())
                .flatMap(id -> correctionRepository.findByIdAndAttemptId(id, attempt.getId()))
                .filter(correction -> !correction.isEvidenceOnly())
                .map(correction -> toResponse(attempt, correction, callerId, true, true, false))
                .orElseGet(() -> currentResponse(attempt, callerId, false, true));
        boolean noCompile = EngineCorrectionStatus.NO_COMPILE.name().equals(grade.status());
        response.setStatus(noCompile ? EngineResultStatus.NO_COMPILE : EngineResultStatus.COMPLETED);
        response.setQuality(noCompile ? null : grade.quality());
        return response;
    }

    /**
     * Completes the grade revision the Motor must use: the newest adjustment, or revision 1 with the
     * correction quality when the attempt has none. A final correction closed without quality
     * (NO_COMPILE) counts as 0.00. The audit of the newest adjustment (id, reason, professor and
     * instant) is added for the professors; the Motor ignores it, since every adjustment reaches it as an
     * event (Motor contract v0.3, section 7). Only the Motor and the professors read it.
     * @param attemptId the attempt
     * @param response the correction answer to complete
     * @return the same answer, with its grade revision and final quality
     */
    private CorrectionResponse withGradeRevision(String attemptId, CorrectionResponse response) {
        Optional<GradeAdjustment> newest = gradeAdjustments.latest(attemptId);
        response.setGradeRevision(newest.map(GradeAdjustment::gradeRevision)
                .orElse(AttemptGradeAdjustmentService.CORRECTION_REVISION));
        response.setFinalQuality(newest.map(GradeAdjustment::quality).orElseGet(() -> sourceGrade(response)));
        newest.ifPresent(adjustment -> {
            response.setAuditId(adjustment.adjustmentId());
            response.setReasonForAdjustment(adjustment.reason());
            response.setPerformedByUserId(adjustment.performedBy());
            response.setRectifiedAt(adjustment.confirmedAt());
        });
        return response;
    }

    /**
     * Reads the grade a correction counts for in the history. A pending correction has no grade yet,
     * so it stays null instead of counting as 0.00.
     * @param response the correction answer
     * @return its quality, {@link AttemptGradeAdjustmentService#NO_QUALITY_SOURCE_GRADE} when it is
     *         closed without quality, or null while it is pending
     */
    private static BigDecimal sourceGrade(CorrectionResponse response) {
        if (response.getQuality() == null && response.getGradingFeedback() != null) {
            return response.getGradingFeedback().grade();
        }
        if (response.getQuality() != null || response.getStatus() == EngineResultStatus.PARTIAL_PENDING) {
            return response.getQuality();
        }
        return AttemptGradeAdjustmentService.NO_QUALITY_SOURCE_GRADE;
    }

    /**
     * Loads an attempt and applies the existing role and ownership policy.
     * @param attemptId the authorized attempt identifier
     * @param callerId the authenticated caller identifier
     * @param student whether ownership restrictions apply
     * @param serviceCaller whether the authenticated caller is a microservice
     * @return the authorized read result
     */
    @Transactional(readOnly = true)
    public AttemptEntity authorizedAttempt(String attemptId, String callerId, boolean student, boolean serviceCaller) {
        AttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> accessPolicy.missingAttempt(new AttemptNotFoundException(attemptId)));
        accessPolicy.authorize(attempt, callerId, student, serviceCaller,
                AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND);
        return attempt;
    }

    /**
     * Loads an attempt for a review exchange, which has no gateway organization headers: the
     * teaching assignment is checked without the request-scoped tenant guard because the signed
     * review ticket already binds the attempt and the teacher.
     * @param attemptId the attempt
     * @param callerId the teacher of the review session
     * @return the attempt
     */
    public AttemptEntity authorizedAttemptForReview(String attemptId, String callerId) {
        AttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> accessPolicy.missingAttempt(new AttemptNotFoundException(attemptId)));
        accessPolicy.authorizeReview(attempt, callerId);
        return attempt;
    }

    private EngineCorrectionEntity latest(String attemptId) {
        return correctionRepository
                .findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(attemptId, EngineCorrectionStatus.PARTIAL)
                .filter(correction -> !correction.isEvidenceOnly())
                .or(() -> correctionRepository.findFirstByAttemptIdOrderByCreationDatetimeDesc(attemptId)
                        .filter(correction -> !correction.isEvidenceOnly()))
                .orElseThrow(() -> new CorrectionNotFoundException(attemptId));
    }

    /**
     * Reads an internal correction or the effective publication of a stable feedback ID
     * only within its authorized attempt. It never overlays current LLM feedback on an internal row.
     * @param attemptId the authorized attempt identifier
     * @param correctionId the stored correction identifier
     * @param callerId the authenticated caller identifier
     * @param student whether ownership restrictions apply
     * @param serviceCaller whether the authenticated caller is a microservice
     * @return the authorized read result
     */
    @Transactional(readOnly = true)
    public CorrectionResponse findById(String attemptId, java.util.UUID correctionId, String callerId,
            boolean student, boolean serviceCaller) {
        AttemptEntity attempt = authorizedAttempt(attemptId, callerId, student, serviceCaller);
        boolean planPinned = gradingFeedback.planPinned(attemptId);
        var internal = correctionRepository.findByIdAndAttemptId(correctionId, attemptId)
                .filter(correction -> !correction.isEvidenceOnly()
                        && (!planPinned || correction.getStatus() == EngineCorrectionStatus.NO_COMPILE));
        if (internal.isPresent()) {
            return toResponse(attempt, internal.orElseThrow(), callerId, serviceCaller, true, student);
        }
        return gradingFeedback.publishedForAttempt(attemptId).filter(value -> correctionId.equals(value.feedbackId()))
                .map(value -> publishedResponse(attempt, value, callerId, student, serviceCaller))
                .orElseThrow(() -> new CorrectionNotFoundException(attemptId));
    }

    /**
     * Reads a bounded summary of stored evidence without reevaluation.
     * @param attemptId the authorized attempt identifier
     * @param callerId the authenticated caller identifier
     * @param student whether ownership restrictions apply
     * @param serviceCaller whether the authenticated caller is a microservice
     * @param language the requested Accept-Language value
     * @return the authorized read result
     */
    @Transactional(readOnly = true)
    public ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse summary(String attemptId, String callerId,
            boolean student, boolean serviceCaller, String language) {
        AttemptEntity attempt = authorizedAttempt(attemptId, callerId, student, serviceCaller);
        var published = gradingFeedback.publishedForAttempt(attemptId);
        if (published.isPresent()) {
            var response = publishedResponse(attempt, published.orElseThrow(), callerId, student, serviceCaller);
            return CorrectionSummaryMapper.map(response, List.of(), submissionReadPolicy.configuration(attempt).isPresent(), language);
        }
        if (gradingFeedback.planPinned(attemptId)) {
            return compilationFailure(attemptId)
                    .map(correction -> summaryOf(attempt, correction, callerId, student, serviceCaller, language))
                    .orElseGet(() -> CorrectionSummaryMapper.map(pendingPlan(attempt), List.of(),
                            submissionReadPolicy.configuration(attempt).isPresent(), language));
        }
        EngineCorrectionEntity correction = latest(attemptId);
        return summaryOf(attempt, correction, callerId, student, serviceCaller, language);
    }

    /**
     * Summarizes stored evidence without reevaluating it.
     * @param attempt the authorized attempt
     * @param correction the correction to read
     * @param callerId the authenticated caller
     * @param student whether the caller is limited to their own attempts
     * @param serviceCaller whether the caller is another microservice
     * @param language the requested Accept-Language value
     * @return the authorized summary
     */
    private ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse summaryOf(AttemptEntity attempt,
            EngineCorrectionEntity correction, String callerId, boolean student, boolean serviceCaller,
            String language) {
        CorrectionResponse response = toResponse(attempt, correction, callerId, serviceCaller, false, student);
        List<FeedbackItem> items = studentFeedbackItems(
                mapper.readFeedbackItems(correction.getFeedbackItems()).orElse(List.of()),
                student ? hiddenCaseNames(correction) : Set.of());
        if (correction.getStatus() == EngineCorrectionStatus.PARTIAL) {
            items = items.stream().filter(item -> item.source()
                    == ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource.STATIC).toList();
            if (items.isEmpty()) {
                items = mapper.toStaticReport(dimensionRepository.findAllByEngineCorrectionId(correction.getId()))
                        .map(report -> java.util.stream.Stream.concat(report.getComplexityIssues().stream(),
                                report.getStyleIssues().stream()).toList()).orElse(List.of());
            }
        }
        if (items.stream().anyMatch(item -> "RESULT_EVIDENCE_MISMATCH".equals(item.category()))) {
            log.warn("Correction {} has a weighted-result evidence mismatch", correction.getId());
        }
        return CorrectionSummaryMapper.map(response, items, submissionReadPolicy.configuration(attempt).isPresent(), language);
    }

    private CorrectionResponse publishedResponse(AttemptEntity attempt, LlmGradingFeedbackService.Published published,
            String callerId, boolean student, boolean serviceCaller) {
        boolean exposeChallengeVersion = serviceCaller
                || !student && challengeAccess.canEdit(attempt.getPracticalChallenge(), callerId);
        var evidence = correctionRepository
                .findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(attempt.getId());
        List<FeedbackItem> gateItems = publishedGateItems(evidence, published.gradingPlan(), student);
        return CorrectionResponse.builder()
                .attemptId(attempt.getId())
                .challengeId(attempt.motorChallengeId())
                .variantId(attempt.getPracticalChallenge().getId())
                .correctionId(published.feedbackId())
                .status(EngineResultStatus.COMPLETED)
                .feedback(gateLines(published.content().summary(), gateItems))
                .feedbackItems(gateItems)
                .dimensions(List.of())
                .profileVersion(null)
                .gradingFeedback(GradingFeedbackResponse.from(published))
                .gradingPlan(published.gradingPlan())
                .gradedWith(student || serviceCaller ? null : gradingFeedback.gradedWith(attempt.getId()).orElse(null))
                .requiredMinimumsMet(requiredMinimumsMet(evidence, published.gradingPlan()))
                .failedCriteria(failedCriteria(evidence, published.gradingPlan()))
                .quality(published.gradingPlan() == null ? null : published.grade())
                .refactoring(publishedRefactoring(evidence))
                .submittedSha(attempt.getSubmittedSha())
                .challengeVersionSha(exposeChallengeVersion ? attempt.getPracticalChallenge().getVersionCommitSha() : null)
                .evaluatedAt(published.publishedAt())
                .build();
    }

    private static CorrectionResponse pendingPlan(AttemptEntity attempt) {
        return CorrectionResponse.builder().attemptId(attempt.getId()).challengeId(attempt.motorChallengeId())
                .variantId(attempt.getPracticalChallenge().getId())
                .submittedSha(attempt.getSubmittedSha()).status(EngineResultStatus.PARTIAL_PENDING)
                .dimensions(List.of()).profileVersion(null).build();
    }

    /**
     * The student-safe items that explain a failed mandatory condition of a published plan result. They are the same
     * counts-only items a non-plan attempt already receives, read from the evidence correction of the same attempt,
     * and they are returned only when the condition failed, so every other published result keeps an empty list.
     * @param evidence the evidence-only correction of the attempt, read once for the whole response
     * @param plan the published weighted explanation, or null for a standalone LLM publication
     * @param student whether the reader is the student, who must not read names of hidden cases
     * @return the explaining items, never null
     */
    private List<FeedbackItem> publishedGateItems(Optional<EngineCorrectionEntity> evidence,
            GradingPlanViews.Result plan, boolean student) {
        if (!typeGateFailed(evidence, plan)) {
            return List.of();
        }
        return evidence
                .map(correction -> studentFeedbackItems(
                        mapper.readFeedbackItems(correction.getFeedbackItems()).orElse(null),
                        student ? hiddenCaseNames(correction) : Set.<String>of()))
                .map(items -> items.stream().filter(item -> BugFixGrading.CATEGORY.equals(item.category())
                        || RefactoringGrading.CATEGORY.equals(item.category())
                        || UnchangedSubmissionGrading.CATEGORY.equals(item.category())).toList())
                .orElse(List.of());
    }

    /**
     * Whether the mandatory condition of the challenge type failed. A plan result carries the gate itself; a standalone
     * LLM publication reads it from the evidence correction. An unrecorded gate is never a failure.
     * @param evidence the evidence-only correction of the attempt
     * @param plan the published weighted explanation, or null for a standalone LLM publication
     * @return true only when a failed gate was recorded
     */
    private static boolean typeGateFailed(Optional<EngineCorrectionEntity> evidence, GradingPlanViews.Result plan) {
        return plan != null ? Boolean.FALSE.equals(plan.typeGateMet())
                : evidence.map(value -> Boolean.FALSE.equals(value.getTypeGateMet())).orElse(false);
    }

    /**
     * The original minimums fact of a published result: the plan's own, false for a standalone LLM publication whose
     * mandatory condition failed, and null when there is nothing to report (legacy or unrecorded).
     * @param evidence the evidence-only correction of the attempt
     * @param plan the published weighted explanation, or null for a standalone LLM publication
     * @return the fact, or null
     */
    private static Boolean requiredMinimumsMet(Optional<EngineCorrectionEntity> evidence, GradingPlanViews.Result plan) {
        if (plan == null) {
            return typeGateFailed(evidence, null) ? Boolean.FALSE : null;
        }
        return plan.failedMinimumItemIds().isEmpty() && !Boolean.FALSE.equals(plan.typeGateMet());
    }

    private static List<FailedCriterionResponse> failedCriteria(
            Optional<EngineCorrectionEntity> evidence, GradingPlanViews.Result plan) {
        List<FailedCriterionResponse> failed = new java.util.ArrayList<>();
        if (plan != null) {
            plan.items().stream()
                    .filter(item -> plan.failedMinimumItemIds().contains(item.itemId()))
                    .map(item -> new FailedCriterionResponse(item.itemId(), item.score(), item.minimum()))
                    .forEach(failed::add);
        }
        if (typeGateFailed(evidence, plan)) {
            failed.add(new FailedCriterionResponse("challenge_type_gate", null, null));
        }
        return List.copyOf(failed);
    }

    private static List<String> gateLines(String summary, List<FeedbackItem> gateItems) {
        List<String> lines = new java.util.ArrayList<>(List.of(summary));
        gateItems.stream().map(FeedbackItem::message).forEach(lines::add);
        return lines;
    }

    /**
     * Deterministic refactoring facts stay on the internal evidence-only correction. The LLM
     * publication is the academic grade, so the teacher review reads this block from the same
     * attempt instead of expecting Motor to forward it.
     * @param evidence the evidence-only correction of the attempt
     * @return projected evidence, or null for other modalities and older corrections
     */
    private Object publishedRefactoring(Optional<EngineCorrectionEntity> evidence) {
        return evidence
                .map(EngineCorrectionEntity::getRefactoringEvidence)
                .map(RefactoringEvidenceProjection::parse)
                .orElse(null);
    }

    private CorrectionResponse toResponse(AttemptEntity attempt, EngineCorrectionEntity correction, String callerId,
            boolean serviceCaller, boolean includeDimensions, boolean student) {
        EngineResultStatus status = mapper.toDomainStatus(correction.getStatus());
        boolean pending = status == EngineResultStatus.PARTIAL_PENDING;
        boolean exposeChallengeVersion = serviceCaller
                || !student && challengeAccess.canEdit(attempt.getPracticalChallenge(), callerId);
        Set<String> hiddenCases = student ? hiddenCaseNames(correction) : Set.of();
        return CorrectionResponse.builder()
                .attemptId(attempt.getId())
                .correctionId(correction.getId())
                .challengeId(attempt.motorChallengeId())
                .variantId(attempt.getPracticalChallenge().getId())
                .status(status)
                .verdict(correction.getSuggestedVerdict())
                .quality(pending ? null : correction.getQuality())
                .reason(correction.getReason())
                .feedback(pending ? null : studentFeedbackLines(correction.getFeedback(), hiddenCases))
                .feedbackItems(pending ? null : studentFeedbackItems(
                        mapper.readFeedbackItems(correction.getFeedbackItems()).orElse(null), hiddenCases))
                .dimensions(!includeDimensions ? List.of() : dimensionsOf(attempt, correction, student))
                .refactoring(RefactoringEvidenceProjection.parse(correction.getRefactoringEvidence()))
                .rubric(includeDimensions ? rubricMapper.map(correction).orElse(null) : null)
                .profileVersion(correction.getProfileVersion())
                .engineVersion(correction.getEngineVersion())
                .submittedSha(attempt.getSubmittedSha())
                .challengeVersionSha(exposeChallengeVersion ? attempt.getPracticalChallenge().getVersionCommitSha() : null)
                .evaluatedAt(correction.getCreationDatetime())
                .build();
    }

    /**
     * Names of the failed cases a suite asked to hide, read from the stored
     * evidence of the correctness dimension. A correction stored before the
     * visibility was recorded carries none, and its feedback is then read as it
     * was stored.
     * @param correction the correction being read
     * @return the hidden names, empty when the correction records none
     */
    private Set<String> hiddenCaseNames(EngineCorrectionEntity correction) {
        Optional<DimensionEvidence> correctness = dimensionRepository
                .findAllByEngineCorrectionId(correction.getId()).stream()
                .filter(row -> DimensionType.CORRECTNESS.name().equals(row.getDimension()))
                .findFirst()
                .flatMap(row -> mapper.readEvidence(row.getEvidence()));
        if (correctness.isEmpty() || correctness.get().hiddenFailedCases() == null) {
            return Set.of();
        }
        return Set.copyOf(correctness.get().hiddenFailedCases());
    }

    /**
     * The stored feedback as a student may read it: without the lines that name
     * a case a suite asked to hide. The stored text is never rewritten, so a
     * professor still reads every line.
     * @param feedback the stored feedback, may be null
     * @param hiddenCases the names a suite hid
     * @return the lines a student may read
     */
    private List<String> studentFeedbackLines(String feedback, Set<String> hiddenCases) {
        List<String> lines = feedbackLines(feedback);
        if (lines == null || hiddenCases.isEmpty()) {
            return lines;
        }
        return lines.stream().filter(line -> namesNoHiddenCase(line, hiddenCases)).toList();
    }

    /**
     * The stored feedback items as a student may read them: without the items
     * that carry the name of a case a suite asked to hide, whether in their case
     * name or in their message.
     * @param items the stored items, may be null
     * @param hiddenCases the names a suite hid
     * @return the items a student may read
     */
    private static List<FeedbackItem> studentFeedbackItems(List<FeedbackItem> items, Set<String> hiddenCases) {
        if (items == null || hiddenCases.isEmpty()) {
            return items;
        }
        return items.stream()
                .filter(item -> item.caseName() == null || !hiddenCases.contains(item.caseName()))
                .filter(item -> namesNoHiddenCase(item.message(), hiddenCases))
                .toList();
    }

    private static boolean namesNoHiddenCase(String text, Set<String> hiddenCases) {
        return text == null || hiddenCases.stream().noneMatch(text::contains);
    }

    private List<String> feedbackLines(String feedback) {
        return feedback == null ? null : feedback.lines().toList();
    }

    /**
     * The stored dimensions of a correction. The parse-failure flag of the static analysis is kept on the
     * complexity row only, so it is read once for the whole correction and the style row explains itself
     * with the same flag.
     * @param attempt the attempt the correction belongs to
     * @param correction the stored correction
     * @param student whether the reader is the student
     * @return the dimensions to answer
     */
    private List<EvaluationResponse.DimensionResponse> dimensionsOf(AttemptEntity attempt,
            EngineCorrectionEntity correction, boolean student) {
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());
        boolean parseFailure = rows.stream().anyMatch(row -> DimensionType.COMPLEXITY.name().equals(row.getDimension())
                && row.isParseFailure());
        return rows.stream()
                .map(row -> toDimension(attempt, correction, row, student, parseFailure))
                .flatMap(Optional::stream)
                .toList();
    }

    /**
     * Maps a stored dimension defensively: a token the enums do not know (a legacy
     * row) never fails the read, and an unknown source or state becomes safe. Static metrics and the
     * finding count are completed from the stored columns, so a correction written before the evidence
     * carried them reads the same as a new one.
     * @param attempt the attempt the correction belongs to, for its language
     * @param correction the correction the row belongs to, for the log
     * @param row the stored row
     * @param student whether the reader is the student, who may not see what a suite hid
     * @param parseFailure whether the static analysis of the correction could not parse the source
     * @return the dimension to answer, or empty if the row cannot be identified
     */
    private Optional<EvaluationResponse.DimensionResponse> toDimension(AttemptEntity attempt,
            EngineCorrectionEntity correction, CorrectionDimensionEntity row, boolean student,
            boolean parseFailure) {
        Optional<DimensionType> type = parse(DimensionType.class, row.getDimension());
        if (type.isEmpty()) {
            log.warn("Correction {} has a dimension row with an unknown dimension '{}': left out",
                    correction.getId(), row.getDimension());
            return Optional.empty();
        }
        DimensionState state = parse(DimensionState.class, row.getState()).orElseGet(() -> {
            log.warn("Correction {} has a dimension row with an unknown state '{}': read as not applicable",
                    correction.getId(), row.getState());
            return DimensionState.NOT_APPLICABLE;
        });
        return Optional.of(EvaluationResponse.DimensionResponse.builder()
                .dimension(type.get())
                .source(row.getSource() == null ? null
                        : parse(EvaluationSource.class, row.getSource().name()).orElse(null))
                .state(state)
                .subScore(score(row.getSubScore()))
                .weight(score(row.getWeight()))
                .contribution(score(row.getContribution()))
                .evidence(storedEvidence(type.get(), row, student, parseFailure))
                .reason(DimensionReason.forStored(state, type.get(), row.getWeight(), parseFailure,
                        hasStaticAnalyzer(attempt)))
                .build());
    }

    /**
     * The stored evidence of a dimension, completed with what the row has in columns and an older
     * evidence JSON did not carry: the static metrics and the finding count. It never invents a metric
     * of an analysis that could not be trusted, and a correction whose source could not be parsed gets
     * neither the metrics nor a finding count on any of its static rows, as the live read does.
     * @param type the dimension
     * @param row the stored row
     * @param student whether the reader is the student
     * @param parseFailure whether the static analysis of the correction could not parse all of the source
     * @return the evidence to answer, or null when there is nothing to show
     */
    private DimensionEvidence storedEvidence(DimensionType type, CorrectionDimensionEntity row, boolean student,
            boolean parseFailure) {
        DimensionEvidence stored = mapper.readEvidence(row.getEvidence()).orElse(null);
        DimensionEvidence projected = stored == null ? null
                : student ? stored.forStudent(type) : stored.forProfessor(type);
        boolean scored = DimensionState.COMPLETED.name().equals(row.getState()) && row.getSubScore() != null;
        boolean staticDimension = type == DimensionType.COMPLEXITY || type == DimensionType.STYLE;
        if (!scored || !staticDimension || parseFailure || row.isParseFailure()) {
            return emptyToNull(projected);
        }
        Integer issueCount = issueCountOf(stored);
        if (type == DimensionType.COMPLEXITY) {
            return withMetrics(projected, row.getCyclomaticComplexity(), row.getMaxNestingDepth(), issueCount);
        }
        if (issueCount == null && row.getSubScore() == FULL_SCORE) {
            issueCount = 0;
        }
        return withMetrics(projected, null, null, issueCount);
    }

    /**
     * Rebuilds the evidence with the static metrics and the finding count, keeping every other field as
     * the reader may see it.
     * @param base the projected evidence, may be null
     * @param cyclomatic the stored cyclomatic complexity, may be null
     * @param nesting the stored nesting depth, may be null
     * @param issueCount the stored finding count, may be null
     * @return the completed evidence, or null when it still has nothing
     */
    private static DimensionEvidence withMetrics(DimensionEvidence base, Integer cyclomatic, Integer nesting,
            Integer issueCount) {
        if (base == null && cyclomatic == null && nesting == null && issueCount == null) {
            return null;
        }
        DimensionEvidence completed = base == null
                ? new DimensionEvidence(null, null, null, null, null, null, null, null, null, null, null, null,
                        cyclomatic, nesting, issueCount)
                : new DimensionEvidence(base.findings(), base.issues(), base.testsPassed(), base.testsTotal(),
                        base.failedCases(), base.avgExecutionTimeMs(), base.avgRamKb(), base.timedOutCount(),
                        base.hiddenFailedCases(), base.hiddenResultCounts(), base.suites(), base.components(),
                        cyclomatic, nesting, issueCount);
        return emptyToNull(completed);
    }

    private static DimensionEvidence emptyToNull(DimensionEvidence evidence) {
        return evidence == null || evidence.isEmpty() ? null : evidence;
    }

    /**
     * How many structured findings the stored evidence recorded, with the plain messages as fallback.
     * @param evidence the projected evidence, may be null
     * @return the count, or null when the stored evidence does not say
     */
    private static Integer issueCountOf(DimensionEvidence evidence) {
        if (evidence == null) {
            return null;
        }
        if (evidence.issues() != null) {
            return evidence.issues().size();
        }
        return evidence.findings() == null ? null : evidence.findings().size();
    }

    /**
     * Whether the attempt's language has a static analyzer. A language without one explains its static
     * dimensions as not applicable, which is different from an analysis that failed.
     * @param attempt the attempt
     * @return true when an analyzer is registered for the language
     */
    private boolean hasStaticAnalyzer(AttemptEntity attempt) {
        return ProgrammingLanguage.fromStoredName(attempt.getFrozenLanguage())
                .flatMap(staticAnalyzers::find).isPresent();
    }

    private <E extends Enum<E>> Optional<E> parse(Class<E> type, String token) {
        if (token == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Enum.valueOf(type, token));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    private BigDecimal score(Double value) {
        return value == null ? null : BigDecimal.valueOf(value).setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }
}
