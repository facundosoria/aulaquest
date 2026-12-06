package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.PreparedFeedbackComment;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CalculatedGrade;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTypeGate;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.Comment;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.CriterionFeedback;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackDraftEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackDraftJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** One logical feedback, automatic initial publication and private teacher edits with atomic explicit publication. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CognitiveComplexity", "PMD.PreserveStackTrace"})
public class LlmGradingFeedbackService {
    /** Largest accepted grade on the platform scale. */
    private static final int MAX_GRADE = 100;
    /** Smallest accepted grade on the platform scale. */
    private static final int MIN_GRADE = 0;
    /** Maximum length of an authenticated reviewer identity. */
    private static final int MAX_REVIEWER_LENGTH = 64;
    /** Closed internal academic storage schema, independent of HTTP naming strategies. */
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
            DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    /** Shared safety preparation never performs academic publication. */
    private final GradingFeedbackPreparationService preparation;
    /** Serializes every publication and teacher mutation on the owning attempt. */
    private final AttemptJpaRepository attempts;
    /** Effective published content. */
    private final LlmGradingFeedbackJpaRepository feedback;
    /** Author-private working copies. */
    private final LlmGradingFeedbackDraftJpaRepository drafts;
    /** Shared inference/retention locks, acquired after the attempt lock. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Existing teacher grades prevent a new automatic grade. */
    private final TeacherCorrectionJpaRepository teacherCorrections;
    /** Evidence-only correction that records whether the type's mandatory condition held. */
    private final EngineCorrectionJpaRepository corrections;
    /** Exact private input and output, never reconstructed from authoring content. */
    private final LlmGradingInferenceStore store;
    /** Finality joins the academic publication transaction. */
    private final LlmGradingRetentionService retention;
    /** Initial academic rows and audit revisions always use INSERT, never assigned-ID merge. */
    private final EntityManager em;
    /** Time of publication, not of inference completion. */
    private final Clock clock;
    /** Opens the short publication transaction only after semantic review returns. */
    private final PlatformTransactionManager transactions;
    /** Synchronous publication fact; Motor's outbox joins the academic transaction. */
    private final org.springframework.context.ApplicationEventPublisher events;
    /** Keeps existing draft/revision rules for legacy and global academic owners. */
    private final GradingFeedbackOwnerService owners;
    /** Confirmed rectifications take precedence without rewriting the original plan result. */
    private final ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService gradeAdjustments;
    /** Live state of the plan items, to tell the AI criteria that are still pending. */
    private final ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository planItems;

    /**
     * Internal entry point, deliberately not an HTTP model-output ingestion endpoint.
     * Runtime routing must still verify persisted mode, provenance, live AI permission and spending eligibility.
     * Independent semantic/evidence/confidentiality/no-answer approval is mandatory and runs without DB locks.
     * @param inferenceId completed retained inference
     * @return the same published feedback on an idempotent replay
     */
    @Transactional(propagation = Propagation.NEVER)
    public Published publishAutomatic(UUID inferenceId) {
        var existing = feedback.findById(inferenceId);
        if (existing.isPresent()) {
            requireLegacyPublication(existing.orElseThrow().getAttemptId());
            return published(existing.orElseThrow());
        }
        var snapshot = store.find(inferenceId);
        requireLegacyPublication(snapshot.request().selection().attemptId());
        var prepared = preparation.prepare(snapshot);
        var grade = prepared.grade();
        var content = prepared.content();
        var assessment = prepared.assessment();
        return new TransactionTemplate(transactions).execute(transaction -> {
            lockAttempt(snapshot.request().selection().attemptId());
            requireLegacyPublication(snapshot.request().selection().attemptId());
            var row = lockedInference(inferenceId);
            var current = feedback.findByAttemptId(row.getAttemptId());
            if (current.isPresent()) {
                if (!current.orElseThrow().getId().equals(inferenceId)) {
                    throw new CodeReviewConflictException("The attempt already has published feedback");
                }
                return published(current.orElseThrow());
            }
            if (teacherCorrections.existsByAttemptId(row.getAttemptId()) || row.isRetentionHold() || row.isFeedbackDraftOpen()
                    || row.getState() != GradingInferenceState.COMPLETED || row.getPayloadErasedAt() != null
                    || !snapshot.completed().equals(store.find(inferenceId).completed())) {
                throw new CodeReviewConflictException("The attempt is no longer eligible for automatic publication");
            }
            // A bug-fixing or refactoring attempt whose mandatory condition failed cannot be graded above zero by
            // the model: the numeric breakdown is zeroed so it stays consistent with the effective grade.
            Boolean typeGate = corrections
                    .findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(row.getAttemptId())
                    .map(EngineCorrectionEntity::getTypeGateMet).orElse(null);
            boolean gateFailed = Boolean.FALSE.equals(typeGate);
            BigDecimal effectiveGrade = GradingPlanTypeGate.effectiveGrade(grade.grade(), typeGate);
            String details = JSON.writeValueAsString(grade.criteria().stream().map(value -> gateFailed
                    ? CriterionPoints.legacy(value.criterionId(), BigDecimal.ZERO, value.weight(), BigDecimal.ZERO)
                    : CriterionPoints.legacy(value.criterionId(), value.score(), value.weight(), value.contribution()))
                    .toList());
            List<CorrectedCriterion> breakdown = breakdown(snapshot.request().selection().rubric(), grade, gateFailed);
            var publication = new LlmGradingFeedbackEntity(inferenceId, row.getAttemptId(), effectiveGrade, details,
                    JSON.writeValueAsString(content), clock.instant());
            publication.recordReview(assessment.coreApproved() ? "APPROVED" : "REJECTED",
                    "comments=" + assessment.approvedComments().size(), clock.instant());
            em.persist(publication);
            em.persist(new LlmGradingFeedbackRevisionEntity(publication, null));
            retention.recordCorrectionBoundary(inferenceId, publication.getPublishedAt(), row.isRetentionHold());
            events.publishEvent(new FeedbackPublished(row.getAttemptId(), effectiveGrade, breakdown, gateFailed));
            return published(publication);
        });
    }

    /**
     * Per-criterion breakdown Motor recalculates the grade from, in rubric order, labelled from the
     * pinned rubric because the calculated criteria only carry identities.
     * @param version rubric version pinned to the attempt
     * @param grade validated calculation over that version
     * @param zeroed whether a failed mandatory condition forces every score to zero
     * @return one entry per pinned criterion with its weight and integer score
     */
    private static List<CorrectedCriterion> breakdown(GradingRubricVersion version, CalculatedGrade grade,
            boolean zeroed) {
        Map<String, GradingRubric.Criterion> definitions = version.rubric().criteria().stream()
                .collect(Collectors.toMap(GradingRubric.Criterion::id, Function.identity()));
        return grade.criteria().stream().map(value -> {
            GradingRubric.Criterion definition = definitions.get(value.criterionId());
            return new CorrectedCriterion(
                    value.criterionId(),
                    definition == null ? null : definition.label(),
                    value.weight(),
                    zeroed ? BigDecimal.ZERO : value.score(),
                    GradingPlan.Source.NON_DETERMINISTIC.name(),
                    definition == null ? null : definition.description(),
                    value.feedback(),
                    value.scoringGuidance());
        }).toList();
    }

    /**
     * Contains only the public academic result, never the private model input.
     * @param attemptId attempt whose feedback was published
     * @param grade effective grade after publication
     * @param criteria per-criterion breakdown of the grade, announced to Motor with it
     * @param typeGateFailed whether the mandatory condition of the challenge type failed, so Motor also receives the
     *        veto as {@code required_minimums_met = false}
     */
    public record FeedbackPublished(String attemptId, BigDecimal grade, List<CorrectedCriterion> criteria,
            boolean typeGateFailed) { }

    /**
     * Reads only the effective published version; controllers must authorize the owning
     * student or assigned teacher.
     * @param attemptId owning attempt
     * @return effective publication, empty when none exists
     */
    @Transactional(readOnly = true)
    public Optional<Published> publishedForAttempt(String attemptId) {
        return feedback.findByAttemptId(attemptId).map(this::published);
    }

    /**
     * Private notes the evaluator left for the teacher, read from the retained model output. They are never part of
     * the published content, so a student can never receive them; once the payload is erased they are gone.
     * @param attemptId owning attempt
     * @return the notes of every retained inference of the published feedback, joined; empty when there are none
     */
    @Transactional(readOnly = true)
    public Optional<String> aiNotesForAttempt(String attemptId) {
        return feedback.findByAttemptId(attemptId).map(published -> {
            List<LlmGradingInferenceEntity> rows = published.getPlanRunId() == null
                    ? inferences.findById(published.getId()).stream().toList()
                    : inferences.findAllByPlanRunIdOrderById(published.getPlanRunId());
            return rows.stream().filter(row -> row.getPayloadErasedAt() == null && row.getOutcomeSnapshot() != null)
                    .map(this::notesOf).filter(note -> note != null && !note.isBlank())
                    .collect(Collectors.joining("\n\n"));
        }).filter(notes -> !notes.isBlank());
    }

    private String notesOf(LlmGradingInferenceEntity row) {
        try {
            var completed = store.find(row.getId()).completed();
            return completed == null ? null : completed.notesForTeacher();
        } catch (IllegalStateException unreadable) {
            // The notes are a courtesy: an unreadable retained output must not break the teacher's view.
            return null;
        }
    }

    /**
     * Resolves original routing without exposing private plan content.
     * @param attemptId original attempt
     * @return whether internal corrections are component evidence only
     */
    @Transactional(readOnly = true)
    public boolean planPinned(String attemptId) {
        return em.find(ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity.class, attemptId) != null;
    }

    /**
     * Reads only the authenticated teacher's working copy; never falls back to another
     * teacher's draft.
     * @param attemptId owning attempt
     * @param reviewerId authenticated reviewer
     * @return that reviewer's private working copy, empty when none exists
     */
    @Transactional(readOnly = true)
    public Optional<Draft> ownDraft(String attemptId, String reviewerId) {
        return feedback.findByAttemptId(attemptId).flatMap(value ->
                drafts.findByFeedbackIdAndReviewerId(value.getId(), reviewerId)).map(LlmGradingFeedbackService::draft);
    }

    /**
     * Opens a private copy, preserving all published content and stable comment identities.
     * @param attemptId owning attempt
     * @param reviewerId authenticated reviewer
     * @return the private working copy
     */
    @Transactional
    public Draft openDraft(String attemptId, String reviewerId) {
        var current = lockedFeedback(attemptId);
        requireReviewer(reviewerId);
        var working = drafts.findByFeedbackIdAndReviewerId(current.getId(), reviewerId).orElseGet(() -> {
            var created = new LlmGradingFeedbackDraftEntity(current.getId(), reviewerId, current.getRevision(),
                    current.getPublishedContent(), clock.instant());
            em.persist(created);
            return created;
        });
        owners.setDraftOpen(current, true);
        return draft(working);
    }

    /**
     * Applies textual edits/deletions to the private copy of the caller; scores and original
     * source anchors cannot be changed.
     * @param attemptId owning attempt
     * @param reviewerId authenticated reviewer
     * @param edits textual patch
     * @return the updated private working copy
     */
    @Transactional
    public Draft editDraft(String attemptId, String reviewerId, Edits edits) {
        var current = lockedFeedback(attemptId);
        var working = requiredDraft(current, reviewerId);
        requireCurrent(current, working);
        var original = decode(working.getContent());
        var criterionIds = original.criteria().stream().map(CriterionFeedback::criterionId).collect(Collectors.toSet());
        var commentIds = original.comments().stream().map(Comment::commentId).collect(Collectors.toSet());
        if (edits == null || !criterionIds.containsAll(edits.criterionFeedback().keySet())
                || !commentIds.containsAll(edits.commentBodies().keySet()) || !commentIds.containsAll(edits.removedComments())
                || edits.removedComments().stream().anyMatch(edits.commentBodies()::containsKey)) {
            throw new CodeReviewConflictException("Draft edits must refer to existing criteria and comments");
        }
        var criteria = original.criteria().stream().map(value -> new CriterionFeedback(value.criterionId(),
                edits.criterionFeedback().getOrDefault(value.criterionId(), value.feedback()),
                value.scoringGuidance(), value.strengths(), value.improvements())).toList();
        var comments = original.comments().stream().filter(value -> !edits.removedComments().contains(value.commentId())).map(value -> {
            var comment = value.content();
            return new Comment(value.commentId(), new GradingCodeComment(comment.criterionId(), comment.path(),
                    comment.startLine(), comment.endLine(), edits.commentBodies().getOrDefault(value.commentId(), comment.body())));
        }).toList();
        var content = new GradingFeedbackContent(edits.summary() == null ? original.summary() : edits.summary(), criteria,
                comments, original.language());
        working.saveContent(JSON.writeValueAsString(content), clock.instant());
        return draft(working);
    }

    /**
     * Adds a source-validated teacher observation to the same private working copy,
     * including after payload erasure.
     * @param attemptId owning attempt
     * @param reviewerId authenticated reviewer
     * @param prepared validated observation
     * @return the updated private working copy
     */
    @Transactional
    public Draft addDraftComment(String attemptId, String reviewerId, PreparedFeedbackComment prepared) {
        var current = lockedFeedback(attemptId);
        var working = requiredDraft(current, reviewerId);
        requireCurrent(current, working);
        String submittedSha = owners.submittedSha(current);
        var original = decode(working.getContent());
        if (prepared == null || prepared.content() == null || !submittedSha.equals(prepared.submittedSha())
                || original.criteria().stream().noneMatch(value -> value.criterionId().equals(prepared.content().criterionId()))) {
            throw new CodeReviewConflictException("The new observation does not match the frozen feedback submission and rubric");
        }
        var comments = new java.util.ArrayList<>(original.comments());
        comments.add(new Comment(UUID.randomUUID(), prepared.content()));
        working.saveContent(JSON.writeValueAsString(new GradingFeedbackContent(original.summary(), original.criteria(),
                comments, original.language())), clock.instant());
        return draft(working);
    }

    /**
     * Explicitly publishes the draft of the caller into the SAME logical feedback, with
     * stale-draft conflict protection.
     * @param attemptId owning attempt
     * @param reviewerId authenticated reviewer
     * @return the effective publication
     */
    @Transactional
    public Published publishDraft(String attemptId, String reviewerId) {
        var current = lockedFeedback(attemptId);
        var working = requiredDraft(current, reviewerId);
        requireCurrent(current, working);
        decode(working.getContent());
        current.publishTeacherContent(working.getContent(), clock.instant());
        em.persist(new LlmGradingFeedbackRevisionEntity(current, reviewerId));
        drafts.delete(working);
        drafts.flush();
        owners.setDraftOpen(current, drafts.existsByFeedbackId(current.getId()));
        owners.recordBoundary(current);
        return published(current);
    }

    /**
     * Discards only the private changes of this teacher, without affecting the visible
     * feedback or unrelated holds.
     * @param attemptId owning attempt
     * @param reviewerId authenticated reviewer
     */
    @Transactional
    public void discardDraft(String attemptId, String reviewerId) {
        var current = lockedFeedback(attemptId);
        drafts.findByFeedbackIdAndReviewerId(current.getId(), reviewerId).ifPresent(drafts::delete);
        drafts.flush();
        owners.setDraftOpen(current, drafts.existsByFeedbackId(current.getId()));
    }

    private LlmGradingFeedbackEntity lockedFeedback(String attemptId) {
        lockAttempt(attemptId);
        var current = feedback.findByAttemptId(attemptId)
                .orElseThrow(() -> new CodeReviewConflictException("The attempt has no published grading feedback"));
        em.refresh(current);
        return current;
    }

    private void lockAttempt(String attemptId) {
        attempts.findByIdWithChallengeForUpdate(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
    }

    private void requireLegacyPublication(String attemptId) {
        if (em.find(ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity.class, attemptId) != null) {
            throw new CodeReviewConflictException("A plan component cannot publish a legacy academic correction");
        }
    }

    private LlmGradingInferenceEntity lockedInference(UUID id) {
        return inferences.findByIdForUpdate(id)
                .orElseThrow(() -> new CodeReviewConflictException("The grading inference is unavailable"));
    }

    private LlmGradingFeedbackDraftEntity requiredDraft(LlmGradingFeedbackEntity current, String reviewerId) {
        requireReviewer(reviewerId);
        return drafts.findByFeedbackIdAndReviewerId(current.getId(), reviewerId)
                .orElseThrow(() -> new CodeReviewConflictException("There is no private draft for this reviewer"));
    }

    private static void requireReviewer(String reviewer) {
        if (reviewer == null || reviewer.isBlank() || reviewer.length() > MAX_REVIEWER_LENGTH) {
            throw new IllegalArgumentException("A valid authenticated reviewer is required");
        }
    }

    private static void requireCurrent(LlmGradingFeedbackEntity current, LlmGradingFeedbackDraftEntity working) {
        if (current.getRevision() != working.getBaseRevision()) {
            throw new CodeReviewConflictException("Published feedback changed. Discard and reopen the draft before editing");
        }
    }

    private static GradingFeedbackContent decode(String content) {
        try {
            var decoded = JSON.readValue(content, GradingFeedbackContent.class);
            if (decoded == null) {
                throw new IllegalArgumentException();
            }
            return decoded;
        } catch (RuntimeException invalidContent) {
            throw new IllegalStateException("The stored academic feedback is invalid");
        }
    }

    private Published published(LlmGradingFeedbackEntity value) {
        var manual = teacherCorrections.findFirstByAttemptIdOrderByVersionDescCreationDatetimeDesc(value.getAttemptId());
        BigDecimal grade = value.getGrade();
        if (manual.isPresent() && manual.orElseThrow().getManualScore() != null) {
            double score = manual.orElseThrow().getManualScore();
            if (!Double.isFinite(score) || score < MIN_GRADE || score > MAX_GRADE) {
                throw new IllegalStateException("The authoritative teacher grade is invalid");
            }
            grade = BigDecimal.valueOf(score).setScale(2, java.math.RoundingMode.HALF_UP);
        }
        var plan = value.getPlanRunId() == null ? null : em.find(ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity.class,
                value.getPlanRunId());
        var adjustment = plan == null ? Optional.<ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment>empty()
                : gradeAdjustments.latest(value.getAttemptId());
        grade = adjustment.map(ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment::quality).orElse(grade);
        return new Published(value.getId(), value.getAttemptId(), grade, value.getRevision(),
                value.isTeacherModified() || manual.isPresent() || adjustment.isPresent(), value.getPublishedAt(),
                decode(value.getPublishedContent()),
                plan == null ? null : planView(plan, value.getPlanRunId(),
                        manual.isPresent() || adjustment.map(this::decidedByPeople).orElse(false)));
    }

    /**
     * Builds the explanation of a published plan run from its stored snapshot and the live state of its items.
     * @param plan insert-only publication of the run
     * @param runId original run
     * @param teacherActed whether a teacher correction or a manual or integrity grade revision already exists
     * @return the explanation with the late answers, the pending criteria and the provisional flag
     */
    private GradingPlanViews.Result planView(ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity plan,
            UUID runId, boolean teacherActed) {
        var rows = planItems.findAllByRunIdOrderByItemId(runId);
        var stored = enrichPlanResult(JSON.readValue(plan.getResultContent(), GradingPlanViews.Result.class));
        return withProvisionalState(withLateAnswers(stored, rows), rows, teacherActed);
    }

    /**
     * Shows the score of an AI criterion that answered after the provisional grade was published. The stored
     * explanation is insert-only and keeps the snapshot where that criterion was not applicable, so when a live AI
     * item is evaluated while the stored one is not applicable, the weighted items and the grade are recalculated
     * from the live items with the plan document, and the type gate recorded with the run is applied as at
     * publication. Labels, descriptions and feedback stay the stored ones; a run that was never provisional is
     * returned untouched.
     * @param result stored explanation
     * @param rows current items of the original run
     * @return the explanation with the late answers, or the same one when none applies
     */
    private GradingPlanViews.Result withLateAnswers(GradingPlanViews.Result result,
            List<ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity> rows) {
        if (result == null || result.items() == null || result.planVersionId() == null) {
            return result;
        }
        var evaluated = rows.stream().filter(row -> row.getState()
                == ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED)
                .map(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity::getItemId).collect(Collectors.toSet());
        if (result.items().stream().noneMatch(item -> item.notApplicable() && evaluated.contains(item.itemId()))) {
            return result;
        }
        var version = em.find(GradingPlanVersionEntity.class, result.planVersionId());
        if (version == null || version.getDocumentContent() == null) {
            return result;
        }
        var policy = JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class).policy();
        var calculator = new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator();
        var aiItems = result.items().stream()
                .filter(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                .map(GradingPlanViews.ItemResult::itemId).collect(Collectors.toSet());
        // Another AI criterion that waits for the teacher leaves the calculation like a pending one.
        var results = rows.stream().map(row -> row.getState()
                == ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.REVIEW_REQUIRED
                && aiItems.contains(row.getItemId())
                ? new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult(row.getItemId(),
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING, null)
                : row.result()).toList();
        boolean pending = results.stream().anyMatch(value -> value.state()
                == ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING);
        var calculated = pending ? calculator.calculateProvisional(policy, results)
                : calculator.calculate(policy, results);
        if (calculated.isEmpty()) {
            return result;
        }
        var explanatory = GradingPlanTypeGate
                .apply(calculated.orElseThrow(), result.typeGateMet()).explanatory();
        var live = explanatory.items().stream().collect(Collectors.toMap(
                weighted -> weighted.item().itemId(), Function.identity(), (first, second) -> first));
        var items = result.items().stream().map(item -> {
            var weighted = live.get(item.itemId());
            return weighted == null ? item : new GradingPlanViews.ItemResult(item.itemId(), item.refId(),
                    item.source(), item.weight(), weighted.effectiveWeight(), !weighted.applicable(), item.priority(),
                    item.minimum(), weighted.score(), weighted.exactContribution(), weighted.contribution(),
                    item.label(), item.description(), item.feedback(), item.scoringGuidance(),
                    item.feedbackLanguage(), item.aiPending(), item.nextAttemptAt());
        }).toList();
        boolean suggestedPass = explanatory.suggestedPass() && !Boolean.FALSE.equals(result.typeGateMet());
        return new GradingPlanViews.Result(result.planVersionId(), explanatory.automaticGrade(), suggestedPass,
                explanatory.failedMinimumItemIds(), items, result.typeGateMet(), result.provisional());
    }

    /**
     * Whether a grade revision was decided by a person or by an integrity sanction rather than by the AI.
     * @param adjustment latest grade revision of the attempt
     * @return true for a manual revision or an integrity sanction
     */
    private boolean decidedByPeople(ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment adjustment) {
        var origin = adjustment.origin();
        return origin == ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin.MANUAL
                || origin == ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin.INTEGRITY;
    }

    /**
     * Tells which key graded an attempt, for the teacher's view only. When several AI criteria were graded, a
     * real fallback to the organization key wins over a clean one, so the teacher never misses it. The reason
     * {@code NO_TEACHER_KEY} only says that no teacher key was activated: it is shown as the plain organization key.
     * @param attemptId attempt whose plan operations are read
     * @return the credential that graded it, empty when no receipt said
     */
    public Optional<GradingPlanViews.GradedWith> gradedWith(String attemptId) {
        var rows = inferences.findAllByAttemptIdOrderById(attemptId).stream()
                .filter(row -> row.getPlanOperationId() != null && row.getCredentialScope() != null).toList();
        return rows.stream().filter(row -> GradingAiMetrics.isRealFallback(row.getFallbackReason())).findFirst()
                .or(() -> rows.stream().findFirst())
                .map(row -> new GradingPlanViews.GradedWith(row.getCredentialScope(), row.getModelId(),
                        GradingAiMetrics.isRealFallback(row.getFallbackReason()) ? row.getFallbackReason() : null));
    }

    /**
     * Marks the AI criteria that still wait for the model, from the live state of the items rather than from the
     * snapshot taken when the grade was published, so the view changes by itself when a late answer arrives.
     * @param result stored explanation of the published grade
     * @param rows current items of the original run
     * @param teacherActed whether a teacher correction or a manual or integrity grade revision already exists
     * @return the explanation with the pending criteria and the provisional flag
     */
    private static GradingPlanViews.Result withProvisionalState(GradingPlanViews.Result result,
            List<ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity> rows, boolean teacherActed) {
        if (result == null || result.items() == null) {
            return result;
        }
        var aiItems = result.items().stream()
                .filter(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                .map(GradingPlanViews.ItemResult::itemId).collect(Collectors.toSet());
        var byItem = rows.stream().collect(Collectors.toMap(
                ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity::getItemId, Function.identity(),
                (first, second) -> first));
        var items = result.items().stream().map(item -> {
            var row = byItem.get(item.itemId());
            boolean pending = row != null
                    && row.getState() == ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING;
            return pending ? item.withPending(true, row.getNextActionAt()) : item;
        }).toList();
        // An item that waits for the teacher keeps the grade provisional only until the teacher acts: nothing visits
        // it again, so it would otherwise stay provisional for good.
        boolean provisional = rows.stream().anyMatch(row -> row.getState()
                == ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING)
                || !teacherActed && rows.stream().anyMatch(row -> row.getState()
                == ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.REVIEW_REQUIRED
                && aiItems.contains(row.getItemId()));
        return new GradingPlanViews.Result(result.planVersionId(), result.automaticGrade(), result.suggestedPass(),
                result.failedMinimumItemIds(), items, result.typeGateMet(), provisional);
    }

    private GradingPlanViews.Result enrichPlanResult(
            GradingPlanViews.Result result) {
        if (result == null || result.planVersionId() == null || result.items() == null
                || result.items().stream().allMatch(item -> item.refId() != null)) {
            return result;
        }
        var version = em.find(GradingPlanVersionEntity.class, result.planVersionId());
        if (version == null || version.getDocumentContent() == null) {
            return result;
        }
        var document = JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class);
        var docItems = document.items().stream().collect(Collectors.toMap(
                GradingPlanDocument.Item::itemId,
                Function.identity(),
                (first, second) -> first));
        var items = result.items().stream().map(item -> {
            var docItem = docItems.get(item.itemId());
            if (docItem == null) {
                return item;
            }
            String refId = item.refId() != null ? item.refId() : docItem.refId();
            String label = item.label() != null ? item.label()
                    : (docItem.configuration() == null ? null : docItem.configuration().label());
            String description = item.description() != null ? item.description()
                    : (docItem.configuration() == null ? null : docItem.configuration().description());
            return new GradingPlanViews.ItemResult(
                    item.itemId(), refId, item.source(), item.weight(), item.effectiveWeight(),
                    item.notApplicable(), item.priority(), item.minimum(), item.score(),
                    item.exactContribution(), item.contribution(), label, description,
                    item.feedback(), item.scoringGuidance(), item.feedbackLanguage(), item.aiPending(),
                    item.nextAttemptAt());
        }).toList();
        return new GradingPlanViews.Result(
                result.planVersionId(), result.automaticGrade(), result.suggestedPass(),
                result.failedMinimumItemIds(), items, result.typeGateMet(), result.provisional());
    }

    private static Draft draft(LlmGradingFeedbackDraftEntity value) {
        return new Draft(value.getFeedbackId(), value.getBaseRevision(), decode(value.getContent()));
    }

    /**
     * Internal numeric grade audit; no model-proposed weight or grade is accepted.
     *
     * @param criterionId supplied criterion identity
     * @param score integer score recorded for the criterion
     * @param weight weight actually applied; for a plan this is the renormalized one
     * @param contribution exact weighted contribution
     * @param originalWeight authored weight before any redistribution
     */
    public record CriterionPoints(String criterionId, BigDecimal score, BigDecimal weight, BigDecimal contribution,
                                  BigDecimal originalWeight) {
        /**
         * Legacy shape, where the applied weight is the authored one.
         * @param criterion supplied criterion identity
         * @param points integer score recorded for the criterion
         * @param pinnedWeight pinned rubric weight
         * @param exact exact weighted contribution
         * @return audit entry without any redistribution
         */
        public static CriterionPoints legacy(String criterion, BigDecimal points, BigDecimal pinnedWeight, BigDecimal exact) {
            return new CriterionPoints(criterion, points, pinnedWeight, exact, pinnedWeight);
        }
    }

    /**
     * Internal published view, mapped explicitly to snake_case HTTP DTOs at the web boundary.
     *
     * @param feedbackId stable feedback identity
     * @param attemptId owning attempt
     * @param grade effective grade
     * @param revision publication revision
     * @param teacherModified whether a teacher published any amendment
     * @param publishedAt latest publication instant
     * @param content published guidance
     * @param gradingPlan original safe global explanation, or null for legacy
     */
    public record Published(UUID feedbackId, String attemptId, BigDecimal grade, int revision, boolean teacherModified,
                             Instant publishedAt, GradingFeedbackContent content,
                             GradingPlanViews.Result gradingPlan) {
        /**
         * Preserves the existing legacy internal carrier contract.
         * @param identity stable feedback identity
         * @param owner owning attempt
         * @param score effective grade
         * @param publishedRevision published revision
         * @param amended teacher authority
         * @param timestamp latest publication
         * @param guidance effective guidance
         */
        public Published(UUID identity, String owner, BigDecimal score, int publishedRevision, boolean amended,
                Instant timestamp, GradingFeedbackContent guidance) {
            this(identity, owner, score, publishedRevision, amended, timestamp, guidance, null);
        }
    }

    /**
     * Author-private working copy.
     *
     * @param feedbackId stable feedback identity
     * @param baseRevision published revision the draft was copied from
     * @param content working content
     */
    public record Draft(UUID feedbackId, int baseRevision, GradingFeedbackContent content) {
    }

    /**
     * Text-only patch: omitting fields preserves the automatic or previously published
     * explanation.
     *
     * @param summary replacement general guidance, null to keep the current one
     * @param criterionFeedback replacement explanations by criterion
     * @param commentBodies replacement bodies by comment identity
     * @param removedComments comment identities to drop from the publication
     */
    public record Edits(String summary, Map<String, String> criterionFeedback, Map<UUID, String> commentBodies,
                        Set<UUID> removedComments) {
        /** Copies optional edit collections; null means no edit, not deletion of all previous feedback. */
        @SuppressWarnings("PMD.UnusedAssignment")
        public Edits {
            criterionFeedback = criterionFeedback == null ? Map.of() : Map.copyOf(criterionFeedback);
            commentBodies = commentBodies == null ? Map.of() : Map.copyOf(commentBodies);
            removedComments = removedComments == null ? Set.of() : Set.copyOf(removedComments);
        }

        @Override
        public String toString() {
            return "GradingFeedbackEdits[]";
        }
    }
}
