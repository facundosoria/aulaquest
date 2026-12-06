package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.progress.model.CountedAttemptRule;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * Resolves the best and counted scores of one student at one challenge (G09-HU41).
 *
 * <p>Single owner of the question "which attempt counts and with what value": the progress page,
 * the attempt history and the course grade views all read their scores from here, so a change in
 * the counted-attempt rule cannot make two screens disagree. Preliminary results kept while a
 * manual or deferred evaluation is pending stay private for students, and every score aggregates
 * only results closed with a verdict.
 */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeScoreResolver {
    /** Keeps preliminary manual results private until grading completes. */
    private final ProgressResultVisibility resultVisibility;

    /**
     * Resolves the scores of the attempts the caller passes in.
     *
     * @param attempts attempts of the student at the challenge, in any order
     * @param results academic results of those attempts
     * @param rule configured counted-attempt rule
     * @param studentRequester whether the caller sees the challenge as the student
     * @return scores, the counted attempt identity and the hidden attempts
     */
    public ChallengeScore resolve(
            List<AttemptEntity> attempts,
            List<AttemptResultEntity> results,
            CountedAttemptRule rule,
            boolean studentRequester) {
        List<AttemptEntity> stored = attempts == null ? List.of() : attempts;
        return resolveWithVersions(stored, results, rule, studentRequester, resultVisibility.versionsOf(stored));
    }

    /** Resolves scores using the version batch already loaded for a view.
     * @param attempts displayed attempts
     * @param results academic results
     * @param rule counted-attempt rule
     * @param studentRequester student visibility
     * @param versionsById pinned versions by identity
     * @return visible scores
     */
    public ChallengeScore resolveWithVersions(
            List<AttemptEntity> attempts, List<AttemptResultEntity> results, CountedAttemptRule rule,
            boolean studentRequester, Map<UUID, ChallengeVersionEntity> versionsById) {
        List<AttemptEntity> storedAttempts = attempts == null ? List.of() : attempts;
        List<AttemptResultEntity> storedResults = results == null ? List.of() : results;
        Set<UUID> hiddenAttempts = studentRequester
                ? resultVisibility.hiddenAttempts(storedAttempts, versionsById) : Set.of();

        List<AttemptResultEntity> definitiveResults = ProgressRules.definitiveResults(storedAttempts, storedResults);
        BigDecimal bestScore = ProgressRules.bestScore(definitiveResults.stream()
                .filter(result -> !hiddenAttempts.contains(result.getAttemptId()))
                .toList());
        Map<UUID, AttemptResultEntity> resultsByAttemptId = definitiveResults.stream()
                .collect(Collectors.toMap(
                        AttemptResultEntity::getAttemptId,
                        Function.identity(),
                        (existing, candidate) -> existing));

        // The rule selects among every definitive result, hidden or not, and only then hides the
        // selection: an embargoed latest result must not be replaced by an earlier visible one.
        AttemptEntity counted = ProgressRules.countedAttempt(
                storedAttempts, resultsByAttemptId, rule,
                attempt -> {
                    ChallengeVersionEntity version = attempt.getChallengeVersionId() == null
                            ? null : versionsById.get(attempt.getChallengeVersionId());
                    if (version == null) {
                        throw new IllegalStateException("Pinned challenge version " + attempt.getChallengeVersionId()
                                + " was not found for attempt " + attempt.getId());
                    }
                    return version.getMaxScore();
                });
        if (counted == null) {
            return new ChallengeScore(bestScore, null, null, hiddenAttempts);
        }
        if (hiddenAttempts.contains(counted.getId())) {
            // A visible best would disagree with the teacher's view and hint at the embargoed selection.
            return new ChallengeScore(null, null, null, hiddenAttempts);
        }
        AttemptResultEntity countedResult = resultsByAttemptId.get(counted.getId());
        BigDecimal countedScore = countedResult == null ? null : countedResult.getScore();
        return new ChallengeScore(bestScore, countedScore, counted.getId(), hiddenAttempts);
    }

    /**
     * Identifies the attempts whose preliminary results stay private for the caller.
     *
     * @param attempts attempts under review, of every category
     * @param studentRequester whether the caller sees them as the student
     * @return identities of the hidden attempts
     */
    public Set<UUID> hiddenAttempts(List<AttemptEntity> attempts, boolean studentRequester) {
        return resultVisibility.hiddenAttempts(attempts, studentRequester);
    }

    /** Reuses the full view's version batch for history visibility.
     * @param attempts displayed history
     * @param studentRequester student visibility
     * @param versions pinned versions
     * @return hidden attempt identities
     */
    public Set<UUID> hiddenAttempts(List<AttemptEntity> attempts, boolean studentRequester,
            Map<UUID, ChallengeVersionEntity> versions) {
        return studentRequester ? resultVisibility.hiddenAttempts(attempts, versions) : Set.of();
    }

    /**
     * Scores of one student at one challenge.
     *
     * @param bestScore highest score among definitive results, or {@code null}
     * @param countedScore score of the attempt the configured rule selects, or {@code null}
     * @param countedAttemptId identity of the attempt that defines the counted score, or {@code null}
     * @param hiddenAttempts attempts whose preliminary results were hidden from the caller
     */
    public record ChallengeScore(
            BigDecimal bestScore,
            BigDecimal countedScore,
            UUID countedAttemptId,
            Set<UUID> hiddenAttempts) {

        /** Tells whether any attempt of the challenge was hidden from the caller.
         * @return {@code true} when at least one preliminary result stayed private
         */
        public boolean hasHiddenAttempts() {
            return !hiddenAttempts.isEmpty();
        }
    }
}
