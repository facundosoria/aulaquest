package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingPublicationRejectedException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.Comment;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.CriterionFeedback;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.SemanticReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPublicationSafetyPort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Shared safe preparation, without academic writes or retention finality. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingFeedbackPreparationService {
    /** Independent review has no permissive fallback. */
    private final ObjectProvider<GradingPublicationSafetyPort> safety;

    /**
     * Reviews a trusted retained snapshot outside execution/publication locks.
     * The caller must still revalidate ledger identity, authority and current state.
     * @param snapshot original correlated ledger data, not HTTP model output
     * @return safe content and local rubric arithmetic, not an academic publication
     */
    @Transactional(propagation = Propagation.NEVER)
    @SuppressWarnings("PMD.PreserveStackTrace")
    public Prepared prepare(LlmGradingInferenceStore.Snapshot snapshot) {
        if (snapshot.state() != GradingInferenceState.COMPLETED || snapshot.completed() == null) {
            throw new CodeReviewConflictException("Only a completed retained inference can be published");
        }
        var policy = safety.getIfAvailable();
        if (policy == null) {
            throw new CodeReviewConflictException("Grading publication safety review is unavailable");
        }
        GradingPublicationSafetyPort.Assessment assessment;
        try {
            assessment = policy.assess(snapshot.request(), snapshot.completed(), snapshot.attemptNo());
        } catch (SemanticReviewFailedException failed) {
            // The peer replays this finished failure on every lookup, so waiting for another pass is pointless.
            throw new GradingReviewFailedException("Grading feedback review failed terminally: " + failed.getReason());
        } catch (RuntimeException unavailable) {
            // Peer/private review diagnostics must not escape through the public conflict.
            throw new CodeReviewConflictException("Grading feedback review is unavailable");
        }
        if (assessment == null) {
            throw new CodeReviewConflictException("Grading output has not passed publication safety review");
        }
        if (!assessment.coreApproved()) {
            // The policy ran and answered over an immutable output: the same bytes cannot pass, a corrected
            // answer might, so the named violation travels with the rejection.
            throw new GradingPublicationRejectedException("Grading output has not passed publication safety review",
                    assessment.violation());
        }
        if (assessment.approvedComments().stream()
                .anyMatch(index -> index < 0 || index >= snapshot.completed().comments().size())) {
            throw new GradingPublicationRejectedException("Grading output has not passed publication safety review");
        }
        var grade = new GradingScoreCalculator().calculate(snapshot.request().selection().rubric(),
                snapshot.completed().scores(), snapshot.completed().summary());
        var comments = assessment.approvedComments().stream().sorted().map(index ->
                new Comment(UUID.randomUUID(), snapshot.completed().comments().get(index))).toList();
        String language = FeedbackLanguageResolver.effectiveForGeneration(
                GradingPromptRenderer.withScoringGuidance(
                        snapshot.request().selection().rubric().promptTemplateVersion()),
                snapshot.request().feedbackLanguage());
        var content = new GradingFeedbackContent(grade.summary(), grade.criteria().stream()
                .map(value -> new CriterionFeedback(value.criterionId(), value.feedback(), value.scoringGuidance(),
                        value.strengths(), value.improvements()))
                .toList(), comments, language);
        return new Prepared(snapshot, grade, content, assessment);
    }

    /**
     * Internal safe preparation; a component consumer must not publish its grade.
     */
    public static final class Prepared {
        /** Exact original operation, not a transferable safety flag. */
        private final UUID inferenceId;
        /** Exact input covered by the assessment. */
        private final String payloadHash;
        /** Immutable correlated output actually assessed. */
        private final GradingInferencePort.Completed output;
        /** Local pinned-rubric arithmetic, never a hybrid total. */
        private final GradingScoreCalculator.CalculatedGrade calculatedGrade;
        /** Independently reviewed text. */
        private final GradingFeedbackContent safeContent;
        /** Positive independent review evidence. */
        private final GradingPublicationSafetyPort.Assessment safetyAssessment;

        private Prepared(LlmGradingInferenceStore.Snapshot snapshot, GradingScoreCalculator.CalculatedGrade grade,
                GradingFeedbackContent content, GradingPublicationSafetyPort.Assessment assessment) {
            inferenceId = snapshot.inferenceId();
            payloadHash = snapshot.request().payloadHash();
            output = snapshot.completed();
            calculatedGrade = grade;
            safeContent = content;
            safetyAssessment = assessment;
        }

        /** @return original local rubric arithmetic */
        public GradingScoreCalculator.CalculatedGrade grade() {
            return calculatedGrade;
        }

        /** @return safe content without private prompt data */
        public GradingFeedbackContent content() {
            return safeContent;
        }

        /** @return required positive review evidence */
        public GradingPublicationSafetyPort.Assessment assessment() {
            return safetyAssessment;
        }

        /**
         * Binds the review to exactly what the caller reloaded under its locks.
         * @param snapshot current original retained ledger data
         * @return true only for the same assessed input and output
         */
        public boolean matches(LlmGradingInferenceStore.Snapshot snapshot) {
            return inferenceId.equals(snapshot.inferenceId()) && payloadHash.equals(snapshot.request().payloadHash())
                    && output.equals(snapshot.completed());
        }

        @Override
        public String toString() {
            return "PreparedGradingFeedback[content omitted]";
        }
    }
}
