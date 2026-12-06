package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriterionDescriptorMessages;
import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTypeGate;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanMotorContract;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackRevisionEntity;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeCommentValidator;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanPublicationJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Atomic global owner, shared feedback/retention and existing durable Motor handoff. */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class GradingPlanPublicationService {

    /** Score of a criterion that is fully met. */
    private static final BigDecimal FULL_SCORE = BigDecimal.valueOf(100);
    /** Default Spanish general summary of a global grading plan publication. */
    private static final String DEFAULT_PLAN_SUMMARY =
            "La evaluación automática finalizó. Consultá el desglose de criterios y los mínimos requeridos.";
    /** Localized general summaries for global grading plan publications. */
    private static final Map<String, String> PLAN_SUMMARIES = Map.of(
            "es", DEFAULT_PLAN_SUMMARY,
            "en", "The automatic evaluation has finished. Check the criteria breakdown and the required minimums.",
            "pt", "A avaliação automática foi concluída. Consulte o detalhamento dos critérios e os mínimos exigidos.");
    /** Closed internal academic codec, never a wire naming strategy. */
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Attempt lock precedes run/inference ownership. */
    private final AttemptJpaRepository attempts;
    /** Original run and publication readiness. */
    private final GradingPlanRunJpaRepository runs;
    /** Correction of the delivery, which records whether the mandatory condition of the challenge type held. */
    private final EngineCorrectionJpaRepository corrections;
    /** Stored evidence of the dimensions of a correction, source of the correctness detail. */
    private final CorrectionDimensionJpaRepository dimensions;
    /** Reads the stored evidence of a dimension. */
    private final EngineCorrectionMapper correctionMapper;
    /** Complete accepted tier results. */
    private final GradingPlanRunItemJpaRepository items;
    /** Original canonical content. */
    private final GradingPlanVersionJpaRepository versions;
    /** Safe private LLM components only. */
    private final GradingPlanLlmResultJpaRepository components;
    /** Immutable global numeric explanation. */
    private final GradingPlanPublicationJpaRepository publications;
    /** Existing stable student-visible feedback owner. */
    private final LlmGradingFeedbackJpaRepository feedback;
    /** Existing authoritative teacher grades. */
    private final TeacherCorrectionJpaRepository teachers;
    /** Real original operations, locked before finality. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Existing academic finality, applied to every real operation. */
    private final GradingFeedbackOwnerService owners;
    /** Explicit agreed compatibility is required; no default implementation exists. */
    private final ObjectProvider<GradingPlanMotorContract> contract;
    /** Same durable outbox/V85 path used by legacy. */
    private final MotorCorrectionPublisher motor;
    /** Optional bounded counters; they never change grading. */
    private final GradingAiMetrics metrics;
    /** Fresh state and INSERT-only academic owners. */
    private final EntityManager em;
    /** Shared publication clock. */
    private final Clock clock;

    /**
     * Publishes all accepted original criteria exactly once, never a subtotal.
     * @param runId original frozen run
     * @return stable feedback identity, or empty when teacher authority superseded it or the grade cannot be
     *         announced consistently (the run then waits in {@code REVIEW_REQUIRED} with a durable reason)
     */
    @Transactional
    public Optional<UUID> publish(UUID runId) {
        String attemptId = runs.findAttemptIdentity(runId).orElseThrow(() -> conflict("The original grading run is unavailable"));
        var attempt = attempts.findByIdWithChallengeForUpdate(attemptId).orElseThrow();
        em.refresh(attempt);
        var run = runs.findLocked(runId).orElseThrow();
        em.refresh(run, LockModeType.PESSIMISTIC_WRITE);
        if (run.isRetest()) {
            throw conflict("A retest run is never published: its grade is a proposal that a retest batch confirms");
        }
        if (publications.existsById(runId)) {
            if (!feedback.existsById(runId)) {
                throw conflict("The original global feedback is unavailable");
            }
            return Optional.of(runId);
        }
        if (teachers.existsByAttemptId(attemptId)) {
            run.transition(GradingPlanRunEntity.State.SUPERSEDED_BY_TEACHER, null);
            return Optional.empty();
        }
        if (run.getState() != GradingPlanRunEntity.State.READY_TO_PUBLISH
                || !Objects.equals(run.getSubmittedSha(), attempt.getSubmittedSha())
                || feedback.findByAttemptId(attemptId).isPresent()) {
            throw conflict("The original plan is not eligible for global publication");
        }
        if (!"AUTOMATIC".equals(attempt.getGradingMode())) {
            throw conflict("A global grading plan requires an explicit AUTOMATIC grading mode");
        }
        var document = JSON.readValue(versions.findById(run.getPlanVersionId()).orElseThrow().getDocumentContent(),
                GradingPlanDocument.class);
        var rows = items.findAllByRunIdOrderByItemId(runId);
        rows.forEach(em::refresh);
        boolean provisional = rows.stream().anyMatch(value -> value.getState() == GradingPlanItemResult.State.AI_PENDING);
        var results = rows.stream().map(value -> value.result()).toList();
        var calculator = new GradingPlanCalculator();
        var calculated = (provisional ? calculator.calculateProvisional(document.policy(), results)
                : calculator.calculate(document.policy(), results))
                .orElseThrow(() -> conflict("Every original criterion must be safely resolved before publication"));
        Boolean typeGate = corrections.findByExecutionId(run.getExecutionId())
                .map(EngineCorrectionEntity::getTypeGateMet).orElse(null);
        var gated = GradingPlanTypeGate.apply(calculated, typeGate);
        var effective = gated.effective();
        if (!motor.canAnnouncePlan(effective)) {
            // Returning (not throwing) commits the transition; a thrown exception would roll it back and the
            // dispatcher would retry the same deterministic failure forever.
            run.requireReview(GradingPlanRunService.ReviewReason.GRADE_NOT_REPRESENTABLE.name());
            log.warn("GRADING_PLAN_RUN_REVIEW_REQUIRED runId={} reason={}", runId,
                    GradingPlanRunService.ReviewReason.GRADE_NOT_REPRESENTABLE);
            return Optional.empty();
        }
        var compatible = contract.getIfAvailable();
        if (compatible == null) {
            throw conflict("The hybrid Motor minimum-verdict contract has not been approved");
        }
        compatible.requireCompatible(attemptId, runId, effective);
        lockAndValidateOperations(runId);
        String language = attempt.getFeedbackLanguage() == null
                ? FeedbackLanguageResolver.FALLBACK_LANGUAGE : attempt.getFeedbackLanguage();
        var content = safeContent(document, rows, run.getExecutionId(), language);
        var explanatory = withItemMetadata(gated.explanatory(), document, content, language);
        var effectiveWithMetadata = withItemMetadata(effective, document, content, language);
        var now = clock.instant();
        em.persist(new GradingPlanPublicationEntity(run, effectiveWithMetadata.automaticGrade(),
                JSON.writeValueAsString(GradingPlanViews.Result.from(run.getPlanVersionId(), explanatory,
                        typeGate)), now));
        var published = LlmGradingFeedbackEntity.forPlan(run, effectiveWithMetadata.automaticGrade(),
                JSON.writeValueAsString(effectiveWithMetadata.items().stream()
                .map(value -> new LlmGradingFeedbackService.CriterionPoints(value.item().itemId(), value.score(), value.effectiveWeight(),
                        value.exactContribution(), value.item().weight())).toList()), JSON.writeValueAsString(content), now);
        published.recordReview("APPROVED", "All original components accepted", now);
        em.persist(published);
        em.persist(new LlmGradingFeedbackRevisionEntity(published, null));
        owners.recordBoundary(published);
        run.transition(GradingPlanRunEntity.State.PUBLISHED, null);
        em.flush();
        motor.publishPlan(attemptId, runId, effectiveWithMetadata, gated.gateFailed());
        if (provisional) {
            metrics.provisionalPublished();
            log.info("GRADING_PLAN_PROVISIONAL_PUBLISHED runId={}", runId);
        }
        return Optional.of(runId);
    }

    private static GradingPlanCalculator.CalculatedGrade withItemMetadata(
            GradingPlanCalculator.CalculatedGrade grade, GradingPlanDocument document,
            GradingFeedbackContent content, String language) {
        var docItems = document.items().stream().collect(Collectors.toMap(
                GradingPlanDocument.Item::itemId, Function.identity()));
        var criteriaById = content.criteria().stream().collect(Collectors.toMap(
                GradingFeedbackContent.CriterionFeedback::criterionId, Function.identity()));
        var enriched = grade.items().stream().map(weighted -> {
            var docItem = docItems.get(weighted.item().itemId());
            var criterionFeedback = criteriaById.get(weighted.item().itemId());
            String refId = docItem == null ? null : docItem.refId();
            String label = docItem == null || docItem.configuration() == null
                    ? null : docItem.configuration().label();
            String description = docItem == null || docItem.configuration() == null
                    ? null : docItem.configuration().description();
            String guidance = criterionFeedback == null ? null : criterionFeedback.scoringGuidance();
            var localized = localizedDeterministic(docItem, language);
            if (localized != null) {
                // Automatic criteria are described in the attempt language, never in the authoring locale.
                label = localized.label();
                description = localized.description();
                guidance = localized.scoringGuidance();
            }
            String itemFeedback = criterionFeedback == null ? null : criterionFeedback.feedback();
            return weighted.withMetadata(refId, label, description, itemFeedback, guidance);
        }).toList();
        return new GradingPlanCalculator.CalculatedGrade(grade.automaticGrade(), grade.suggestedPass(),
                grade.failedMinimumItemIds(), enriched);
    }

    private static CriterionDescriptorMessages.LocalizedDescriptor localizedDeterministic(
            GradingPlanDocument.Item docItem, String language) {
        if (docItem == null || docItem.source() != GradingPlan.Source.DETERMINISTIC) {
            return null;
        }
        String storedLabel = docItem.configuration() == null ? null : docItem.configuration().label();
        return CriterionDescriptorMessages
                .findDeterministic(docItem.refId(), docItem.itemId(), storedLabel, language)
                .orElse(null);
    }

    private void lockAndValidateOperations(UUID runId) {
        var pending = items.findPendingAiOperations(runId);
        for (var row : inferences.findAllByPlanRunIdOrderById(runId)) {
            em.refresh(row, LockModeType.PESSIMISTIC_WRITE);
            if (pending.contains(row.getId())) {
                // Its answer is still to come, so it has neither a completed outcome nor an accepted component.
                continue;
            }
            if (row.getState() != GradingInferenceState.COMPLETED || row.isRetentionHold() || row.isFeedbackDraftOpen()
                    || row.getPayloadErasedAt() != null || row.getCorrectionFinalizedAt() != null || !components.existsById(row.getId())) {
                throw conflict("A private component is no longer eligible for global publication");
            }
        }
    }

    private GradingFeedbackContent safeContent(GradingPlanDocument document,
            List<GradingPlanRunItemEntity> rows, UUID executionId, String language) {
        List<GradingFeedbackContent.CriterionFeedback> criteria = new ArrayList<>();
        List<GradingFeedbackContent.Comment> comments = new ArrayList<>();
        List<String> llmLanguages = new ArrayList<>();
        for (var item : document.items()) {
            if (rows.stream().anyMatch(value -> value.getItemId().equals(item.itemId())
                    && value.getState() == GradingPlanItemResult.State.NOT_APPLICABLE)) {
                continue;
            }
            if (item.source() == GradingPlan.Source.DETERMINISTIC) {
                var measured = rows.stream().filter(value -> value.getItemId().equals(item.itemId())).findFirst();
                String detail = isCorrectness(item) ? correctnessDetail(executionId) : "";
                criteria.add(new GradingFeedbackContent.CriterionFeedback(item.itemId(),
                        deterministicFeedback(measured.map(GradingPlanRunItemEntity::getScore)
                                .orElse(null), measured.map(
                                        GradingPlanRunItemEntity::getStudentEvidence)
                                .orElse(null)) + detail));
            } else if (rows.stream().anyMatch(value -> value.getItemId().equals(item.itemId())
                    && value.getState() == GradingPlanItemResult.State.AI_PENDING)) {
                criteria.add(new GradingFeedbackContent.CriterionFeedback(item.itemId(),
                        CriterionDescriptorMessages.pendingFeedback(language)));
            } else {
                var content = acceptedLlmComponent(item, rows);
                llmLanguages.add(content.language());
                criteria.addAll(content.criteria());
                comments.addAll(content.comments());
            }
        }
        String generatedLanguage = resolveCommonLlmLanguage(llmLanguages);
        return new GradingFeedbackContent(planSummary(generatedLanguage),
                criteria, comments.stream().limit(GradingCodeCommentValidator.MAX_COMMENTS).toList(),
                generatedLanguage);
    }

    private static String resolveCommonLlmLanguage(List<String> llmLanguages) {
        if (llmLanguages.isEmpty() || llmLanguages.stream().anyMatch(Objects::isNull)) {
            return null;
        }
        String first = llmLanguages.getFirst();
        return llmLanguages.stream().allMatch(first::equals) ? first : null;
    }

    private GradingFeedbackContent acceptedLlmComponent(GradingPlanDocument.Item item,
            List<GradingPlanRunItemEntity> rows) {
        var operation = rows.stream()
                .filter(value -> value.getItemId().equals(item.itemId())).findFirst().orElseThrow();
        var accepted = components.findById(operation.getId())
                .orElseThrow(() -> conflict("An accepted safe component is unavailable"));
        var content = JSON.readValue(accepted.getFeedbackContent(), GradingFeedbackContent.class);
        if (operation.getScore().compareTo(BigDecimal.valueOf(accepted.getScore())) != 0
                || content.criteria().size() != 1 || !content.criteria().getFirst().criterionId().equals(item.itemId())) {
            throw conflict("The accepted component does not match its original global item");
        }
        return content;
    }

    private static String planSummary(String language) {
        return language == null ? DEFAULT_PLAN_SUMMARY : PLAN_SUMMARIES.getOrDefault(language, DEFAULT_PLAN_SUMMARY);
    }

    private static boolean isCorrectness(GradingPlanDocument.Item item) {
        return item.refType() == GradingPlanDocument.ReferenceType.DIMENSION
                && DimensionType.CORRECTNESS.name().equals(item.refId());
    }

    /**
     * What a student may read of the tests behind the correctness criterion: the counts and the visible failed
     * cases of the correction of the run, projected by the same rule the correction view applies.
     * @param executionId the execution the plan run graded
     * @return the sentence to append, or an empty string when the correction records no readable evidence
     */
    private String correctnessDetail(UUID executionId) {
        return corrections.findByExecutionId(executionId)
                .flatMap(correction -> dimensions.findAllByEngineCorrectionId(correction.getId()).stream()
                        .filter(row -> DimensionType.CORRECTNESS.name().equals(row.getDimension())).findFirst())
                .flatMap(row -> correctionMapper.readEvidence(row.getEvidence()))
                .map((DimensionEvidence evidence) -> evidence.forStudent(DimensionType.CORRECTNESS))
                .map(CorrectnessFeedbackDetail::of).orElse("");
    }

    /**
     * Feedback of a deterministic criterion that states what was measured instead of a fixed acceptance.
     * @param score measured score of the criterion between 0 and 100, null when it carries none
     * @param evidence what the criterion found, worded for the student, or null when it found nothing to report
     * @return a short sentence that matches the score, followed by what was found
     */
    static String deterministicFeedback(BigDecimal score, String evidence) {
        String base = deterministicFeedback(score);
        return evidence == null || evidence.isBlank() ? base : base + " Qué se encontró: " + evidence.strip();
    }

    /**
     * Sentence of a deterministic criterion that carries no evidence.
     * @param score measured score of the criterion between 0 and 100, null when it carries none
     * @return a short sentence that matches the score
     */
    static String deterministicFeedback(BigDecimal score) {
        if (score == null) {
            return "Se midió el criterio.";
        }
        var rounded = score.setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        var shown = rounded.toPlainString();
        if (rounded.signum() <= 0) {
            return "El criterio no se cumple (" + shown + " de 100).";
        }
        if (rounded.compareTo(FULL_SCORE) >= 0) {
            return "El criterio se cumple plenamente (" + shown + " de 100).";
        }
        return "El criterio se cumple parcialmente (" + shown + " de 100).";
    }

    private static GradingPlanConflictException conflict(String message) {
        return new GradingPlanConflictException(message);
    }
}
