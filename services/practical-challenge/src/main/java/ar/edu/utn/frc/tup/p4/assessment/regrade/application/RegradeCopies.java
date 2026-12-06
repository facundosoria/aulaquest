package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Rebuilds, from a stored re-correction, the copy that was committed and its pinned rubric. The copy
 * is the frozen submission with the same suggestions applied again. Suggestions of a published review
 * are immutable and the applier is deterministic, so the rebuilt copy is the committed one.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RegradeCopies {

    /** Entity name of an attempt in input errors. */
    private static final String ATTEMPT = "Attempt";

    /** Frozen files and the rubric pinned to the attempt, read only. */
    private final RegradeInputs inputs;

    /**
     * Comments of the review, immutable once published. It reads the sealed originals on purpose: a regrade of a
     * review with post-publication revisions is rejected at request time, so stored regrades stay reproducible.
     */
    private final AttemptCodeReviewRepository reviews;

    /** Attempts, read only, to resolve the rubric. */
    private final AttemptJpaRepository attempts;

    /** References stored with a retest run, which win over the ones pinned to the attempt; null when absent. */
    private RegradeReferenceOverrides overrides;

    /**
     * Wires the store of the references of a retest run, absent when no consumer needs it.
     * @param referenceOverrides the store
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReferenceOverrides(RegradeReferenceOverrides referenceOverrides) {
        this.overrides = referenceOverrides;
    }

    /**
     * Rebuilds the copy of a re-correction.
     * @param regrade the stored re-correction
     * @return the frozen files with its applied suggestions, or the frozen files as they are for a retest, which
     *         has no review
     */
    public List<SourceFile> copyOf(AttemptRegrade regrade) {
        if (regrade.codeReviewId() == null) {
            return inputs.files(regrade.attemptId());
        }
        Set<UUID> applied = Set.copyOf(regrade.appliedCommentIds());
        List<CodeComment> comments = reviews.findComments(regrade.codeReviewId()).stream()
                .filter(comment -> applied.contains(comment.commentId())).toList();
        return SuggestionApplier.apply(inputs.files(regrade.attemptId()), comments);
    }

    /**
     * Reads the rubric pinned to the attempt of a re-correction.
     * @param regrade the stored re-correction
     * @return the pinned profile
     * @throws EngineInputNotFoundException if the attempt is unknown
     */
    public EvaluationProfile profileOf(AttemptRegrade regrade) {
        if (overrides != null) {
            var stored = overrides.profileOf(regrade.regradeId());
            if (stored.isPresent()) {
                return inputs.profileById(stored.get());
            }
        }
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(regrade.attemptId())
                .orElseThrow(() -> new EngineInputNotFoundException(ATTEMPT, regrade.attemptId()));
        return inputs.profile(attempt);
    }

    /** Reads the pinned bug-fixing baseline of this regrade's attempt.
     * @param regrade regrade row
     * @return pinned references, or null for another challenge type
     */
    public BugFixEvaluationReferences bugFixReferencesOf(AttemptRegrade regrade) {
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(regrade.attemptId())
                .orElseThrow(() -> new EngineInputNotFoundException(ATTEMPT, regrade.attemptId()));
        if (overrides != null) {
            var stored = overrides.bugFixOf(regrade.regradeId());
            if (stored.isPresent()) {
                // The stored override keeps only the commits and the baseline; the rule is the one pinned to the attempt.
                var override = stored.get();
                return new BugFixEvaluationReferences(override.templateSha(), override.testsSha(),
                        override.baselineId(), inputs.typeRuleVersion(attempt));
            }
        }
        return inputs.references(attempt);
    }

    /** Reads the pinned refactoring baseline of this regrade's attempt.
     * @param regrade regrade row
     * @return pinned references, or null for another challenge type
     */
    public ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences
            refactoringReferencesOf(AttemptRegrade regrade) {
        if (overrides != null) {
            var stored = overrides.refactoringOf(regrade.regradeId());
            if (stored.isPresent()) {
                return stored.get();
            }
        }
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(regrade.attemptId())
                .orElseThrow(() -> new EngineInputNotFoundException(ATTEMPT, regrade.attemptId()));
        return inputs.refactoringReferences(attempt);
    }

    /** Reads the attempt of this regrade.
     * @param regrade regrade row
     * @return the attempt, read only
     */
    public AttemptEntity attemptOf(AttemptRegrade regrade) {
        return attempts.findByIdWithEvaluationContext(regrade.attemptId())
                .orElseThrow(() -> new EngineInputNotFoundException(ATTEMPT, regrade.attemptId()));
    }

    /** Reads the challenge of this regrade's attempt.
     * @param regrade regrade row
     * @return the challenge
     */
    public ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity challengeOf(AttemptRegrade regrade) {
        return attempts.findByIdWithEvaluationContext(regrade.attemptId())
                .orElseThrow(() -> new EngineInputNotFoundException(ATTEMPT, regrade.attemptId()))
                .getPracticalChallenge();
    }
}
