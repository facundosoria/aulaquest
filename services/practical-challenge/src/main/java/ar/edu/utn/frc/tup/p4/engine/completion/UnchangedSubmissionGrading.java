package ar.edu.utn.frc.tup.p4.engine.completion;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackMessages;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionChangeService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Mandatory condition of every challenge: the student has to change something. A completed evaluation of a
 * submission whose tree equals the starting tree is not a pass: the visible tests of a starter template may pass
 * untouched, and no rubric weight can tell that apart from work. The result is closed with quality zero, not passed
 * and a failed type gate, which is the veto every publication path (legacy announcement, global plan and LLM
 * feedback) already honours, so the grade is neither published as passing nor rewarded. When the change cannot be
 * proven either way the evaluation is returned untouched.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class UnchangedSubmissionGrading {

    /** Category of the feedback item this rule adds. */
    public static final String CATEGORY = "NO_CHANGES";

    /** Key of the message of a submission without changes. */
    public static final String NO_CHANGES_KEY = "feedback.noChanges";

    /** Compares the submission with the starting commit. */
    private final AttemptSubmissionChangeService changes;

    /**
     * Compares the submission of an attempt with its starting commit. It reads Git, so callers keep it outside any
     * database transaction.
     * @param attemptId the attempt being graded
     * @return whether the student changed nothing, empty when it cannot be proven
     */
    public Optional<Boolean> unchanged(String attemptId) {
        return changes.findUnchanged(attemptId);
    }

    /**
     * Applies the rule to an evaluation of an attempt.
     * @param attemptId the attempt being graded
     * @param result the evaluation, as computed so far
     * @return the same evaluation, or a closed one when the student changed nothing
     */
    public EngineResult apply(String attemptId, EngineResult result) {
        if (result == null || result.getStatus() != EngineResultStatus.COMPLETED) {
            return result;
        }
        return apply(changes.findUnchanged(attemptId), result);
    }

    /**
     * Applies the rule with a comparison that was made earlier.
     * @param unchanged whether the student changed nothing, empty when it could not be proven
     * @param result the evaluation, as computed so far
     * @return the same evaluation, or a closed one when the student changed nothing
     */
    public EngineResult apply(Optional<Boolean> unchanged, EngineResult result) {
        if (result == null || result.getStatus() != EngineResultStatus.COMPLETED
                || !unchanged.orElse(Boolean.FALSE)) {
            return result;
        }
        log.warn("A submission equal to its starting tree is graded as not passed");
        FeedbackItem item = FeedbackItem.general(FeedbackSource.CASE, CATEGORY, FeedbackSeverity.ERROR,
                DimensionType.CORRECTNESS, FeedbackMessages.forStudent().get(NO_CHANGES_KEY))
                .withMessage(NO_CHANGES_KEY);
        List<FeedbackItem> items = new ArrayList<>(result.getFeedbackItems());
        items.add(item);
        List<String> texts = new ArrayList<>(result.getFeedback() == null ? List.of() : result.getFeedback());
        texts.add(item.message());
        return result.toBuilder().feedbackItems(items).feedback(texts).typeGateMet(Boolean.FALSE)
                .quality(BigDecimal.ZERO).verdict(Verdict.NOT_PASSED).build();
    }
}
