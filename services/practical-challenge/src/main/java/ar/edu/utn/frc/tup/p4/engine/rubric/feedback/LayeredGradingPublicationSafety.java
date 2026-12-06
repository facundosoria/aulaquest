package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPublicationSafetyPort;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Publication gate that requires both deterministic checks and an independent semantic review.
 *
 * <p>The reviewer is a required dependency. A missing transport fails closed at review
 * time, never falling back to a pattern filter. A semantic verdict never overrides a
 * deterministic rejection.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public final class LayeredGradingPublicationSafety implements GradingPublicationSafetyPort {

    /** Deterministic rejections, applied before any semantic judgement. */
    private final GradingFeedbackGuard guard = new GradingFeedbackGuard();
    /** Independent review of grounding, confidentiality and no-answer policy. */
    private final SemanticFeedbackReviewer semanticReviewer;

    /**
     * Creates the gate with the configured semantic reviewer.
     * @param reviewer independent semantic review
     */
    public LayeredGradingPublicationSafety(SemanticFeedbackReviewer reviewer) {
        this.semanticReviewer = reviewer;
    }

    @Override
    public Assessment assess(GradingInferenceRequest request, GradingInferencePort.Completed output) {
        return assess(request, output, 1);
    }

    @Override
    public Assessment assess(GradingInferenceRequest request, GradingInferencePort.Completed output, int attemptNo) {
        if (request == null || output == null) {
            throw new IllegalArgumentException("A retained request and its output are required");
        }
        Set<GradingFeedbackGuard.Reason> coreReasons = EnumSet.noneOf(GradingFeedbackGuard.Reason.class);
        output.scores().forEach(score -> {
            coreReasons.addAll(guard.criterionFeedbackIssues(request, score.feedback(), score.score()));
            // Guidance, strengths and improvements are student-visible too, so the same deterministic rules apply.
            Stream.of(Stream.ofNullable(score.scoringGuidance()), score.strengths().stream(),
                    score.improvements().stream()).flatMap(texts -> texts)
                    .forEach(text -> coreReasons.addAll(guard.coreIssues(request, text)));
        });
        coreReasons.addAll(guard.coreIssues(request, output.summary()));
        boolean coreClean = coreReasons.isEmpty();
        Set<Integer> cleanComments = new HashSet<>();
        for (int index = 0; index < output.comments().size(); index++) {
            if (guard.commentIssues(request, output.comments().get(index)).isEmpty()) {
                cleanComments.add(index);
            }
        }
        var verdict = semanticReviewer.review(request, output, attemptNo);
        if (verdict == null) {
            throw new IllegalStateException("Semantic feedback review returned no verdict");
        }
        if (!coreClean || !verdict.coreApproved()) {
            // Named reasons only: never student text, model output or private guidance.
            log.warn("GRADING_PUBLICATION_CORE_REJECTED inferenceId={} guard={} semantic={}", request.inferenceId(),
                    coreReasons, verdict.coreApproved() ? "APPROVED" : "REJECTED");
        }
        Set<Integer> approved = new HashSet<>(verdict.approvedComments());
        approved.retainAll(cleanComments);
        // A deterministic rejection is always UNSAFE_TEXT and is never overridden by the semantic verdict.
        String violation = !coreClean ? "UNSAFE_TEXT" : verdict.coreApproved() ? null : verdict.violation();
        return new Assessment(coreClean && verdict.coreApproved(), approved, violation);
    }
}
