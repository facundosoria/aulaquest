package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC access to the similarity tables (V137, V195). Every read and write names the organization, taken from the
 * persisted attempt, so a comparison never crosses organizations.
 *
 * <p>A claimed job holds a lease: its row is {@code CLAIMED} with the {@code claimed_at} of its claim. Every write a
 * job makes first locks its row and checks that lease inside the same transaction, so a job whose claim went back to
 * the queue after {@code claim-timeout} writes nothing: it cannot overwrite the pairs of the job that took the
 * variant after it, and two jobs never rewrite one cohort at the same time.
 */
@Repository
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition", "PMD.TooManyMethods"})
public class SimilarityRepository {

    /** Status of a job nobody has taken. */
    public static final String PENDING = "PENDING";

    /** Status of a job a worker is running. */
    public static final String CLAIMED = "CLAIMED";

    /** Status of a job that finished. */
    public static final String DONE = "DONE";

    /** Status of a job with nothing to compare. */
    public static final String SKIPPED = "SKIPPED";

    /** Status of a job that ran out of tries. */
    public static final String FAILED = "FAILED";

    /** Due jobs looked at in one claim, so a few busy variants cannot hide the others. */
    private static final int CANDIDATES = 20;

    /** Attempts of the same cohort as the job's attempt; {@code own} is the job's attempt row. */
    private static final String SAME_COHORT = "a.course_cohort_id IS NOT DISTINCT FROM own.course_cohort_id";

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the repository.
     * @param jdbcTemplate shared datasource
     */
    public SimilarityRepository(JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
    }

    /**
     * A job taken by a worker.
     *
     * @param attemptId the frozen attempt
     * @param organizationId its organization
     * @param challengeId the challenge the student saw
     * @param variantId the variant row the attempt was drawn to
     * @param tries tries including this one
     * @param claimedAt the moment of the claim, the lease every write of the job checks
     */
    public record Job(String attemptId, UUID organizationId, String challengeId, String variantId, int tries,
            Instant claimedAt) {
    }

    /**
     * The facts of an attempt a comparison needs, read from its persisted row.
     *
     * @param organizationId its organization
     * @param answerSource GIT or INLINE
     * @param submittedSha the delivered commit, null when none
     */
    public record AttemptFacts(UUID organizationId, String answerSource, String submittedSha) {
    }

    /** Thrown by a write of a job whose claim is no longer the current one; the job must stop without writing. */
    public static final class LostClaimException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         * @param attemptId the attempt of the job
         */
        public LostClaimException(String attemptId) {
            super("The similarity job of attempt " + attemptId + " no longer holds its claim");
        }
    }

    /**
     * Registers a job; a second registration of the same attempt does nothing.
     * @param attemptId the frozen attempt
     * @param organizationId its organization
     * @param challengeId the challenge the student saw
     * @param variantId the variant row the attempt was drawn to
     * @param at the registration moment
     */
    public void enqueue(String attemptId, UUID organizationId, String challengeId, String variantId, Instant at) {
        jdbc.update("""
                INSERT INTO attempt_similarity_jobs (attempt_id, organization_id, challenge_id, variant_id, status,
                    tries, created_at, next_attempt_at)
                VALUES (?, ?, ?, ?, 'PENDING', 0, ?, ?)
                ON CONFLICT (attempt_id) DO NOTHING
                """, attemptId, organizationId, challengeId, variantId, Timestamp.from(at), Timestamp.from(at));
    }

    /**
     * Takes the next due job. Two jobs of the same variant never run together, so the second one always sees
     * the fingerprints of the first. The guarantee holds across instances: the claim runs in one transaction
     * that first locks every job row of the candidate variant ({@code FOR UPDATE}), so a concurrent claimer of
     * that variant waits for this commit, then re-reads the rows and finds the job {@code CLAIMED}. The lock
     * lasts only for the claim, not for the comparison; the lease of the claim protects the writes.
     * @param at the moment of the claim
     * @return the job, empty when nothing is due or every due variant already has a running job
     */
    @Transactional
    public Optional<Job> claimNext(Instant at) {
        Instant claimedAt = at.truncatedTo(ChronoUnit.MICROS);
        List<Job> candidates = jdbc.query("""
                SELECT attempt_id, organization_id, challenge_id, variant_id, tries
                FROM attempt_similarity_jobs
                WHERE status = 'PENDING' AND next_attempt_at <= ?
                ORDER BY next_attempt_at, attempt_id LIMIT ?
                """, (row, number) -> new Job(row.getString("attempt_id"), row.getObject("organization_id", UUID.class),
                row.getString("challenge_id"), row.getString("variant_id"), row.getInt("tries") + 1, claimedAt),
                Timestamp.from(at), CANDIDATES);
        for (Job job : candidates) {
            List<String> states = jdbc.query("""
                    SELECT status FROM attempt_similarity_jobs
                    WHERE organization_id = ? AND variant_id = ? ORDER BY attempt_id FOR UPDATE
                    """, (row, number) -> row.getString("status"), job.organizationId(), job.variantId());
            if (states.contains(CLAIMED)) {
                continue;
            }
            int taken = jdbc.update("""
                    UPDATE attempt_similarity_jobs SET status = 'CLAIMED', claimed_at = ?, tries = tries + 1
                    WHERE attempt_id = ? AND status = 'PENDING'
                    """, Timestamp.from(claimedAt), job.attemptId());
            if (taken == 1) {
                return Optional.of(job);
            }
        }
        return Optional.empty();
    }

    /**
     * Gives back the jobs a worker took and never finished. Their lease ends: whatever they still try to write is
     * refused.
     * @param claimedBefore claims older than this moment are released
     * @return how many jobs went back to the queue
     */
    public int releaseStaleClaims(Instant claimedBefore) {
        return jdbc.update("""
                UPDATE attempt_similarity_jobs SET status = 'PENDING', claimed_at = NULL
                WHERE status = 'CLAIMED' AND claimed_at < ?
                """, Timestamp.from(claimedBefore));
    }

    /**
     * Closes a job, only while it still holds its claim.
     * @param job the job
     * @param status DONE or SKIPPED
     * @param algorithmVersion the algorithm the job ran with
     * @param at the closing moment
     * @return whether the job was closed; false when its claim was lost
     */
    public boolean complete(Job job, String status, String algorithmVersion, Instant at) {
        return jdbc.update("""
                UPDATE attempt_similarity_jobs SET status = ?, completed_at = ?, claimed_at = NULL, last_error = NULL,
                    algorithm_version = ?
                WHERE attempt_id = ? AND status = 'CLAIMED' AND claimed_at = ?
                """, status, Timestamp.from(at), algorithmVersion, job.attemptId(),
                Timestamp.from(job.claimedAt())) == 1;
    }

    /**
     * Puts finished jobs that ran with another algorithm back in the queue, a bounded batch at a time, so every
     * frozen attempt is compared again after the algorithm or its settings change. A failed job stays failed.
     * @param algorithmVersion the current algorithm
     * @param limit most jobs put back in one call
     * @param at the moment they become due
     * @return how many jobs went back to the queue
     */
    public int requeueOutdated(String algorithmVersion, int limit, Instant at) {
        return jdbc.update("""
                UPDATE attempt_similarity_jobs SET status = 'PENDING', tries = 0, next_attempt_at = ?
                WHERE attempt_id IN (
                    SELECT attempt_id FROM attempt_similarity_jobs
                    WHERE status IN ('DONE', 'SKIPPED')
                      AND (algorithm_version IS NULL OR algorithm_version <> ?)
                    ORDER BY created_at, attempt_id LIMIT ?)
                """, Timestamp.from(at), algorithmVersion, limit);
    }

    /**
     * Puts a failed job back in the queue for a later try, or gives up on it, only while it still holds its claim.
     * @param job the job
     * @param exhausted whether the job ran out of tries
     * @param errorCode closed code of the failure
     * @param retryAt earliest moment of the next try
     * @return whether the job was updated; false when its claim was lost
     */
    public boolean fail(Job job, boolean exhausted, String errorCode, Instant retryAt) {
        return jdbc.update("""
                UPDATE attempt_similarity_jobs SET status = ?, next_attempt_at = ?, claimed_at = NULL, last_error = ?
                WHERE attempt_id = ? AND status = 'CLAIMED' AND claimed_at = ?
                """, exhausted ? FAILED : PENDING, Timestamp.from(retryAt), errorCode, job.attemptId(),
                Timestamp.from(job.claimedAt())) == 1;
    }

    /**
     * Reads the persisted facts of an attempt, only when it belongs to the organization.
     * @param attemptId the attempt
     * @param organizationId the organization the job was registered with
     * @return the facts, empty when the attempt does not exist in that organization
     */
    public Optional<AttemptFacts> findAttempt(String attemptId, UUID organizationId) {
        return jdbc.query("""
                SELECT organization_id, answer_source, submitted_sha FROM attempts
                WHERE attempt_id = ? AND organization_id = ?
                """, (row, number) -> new AttemptFacts(row.getObject("organization_id", UUID.class),
                row.getString("answer_source"), row.getString("submitted_sha")), attemptId, organizationId)
                .stream().findFirst();
    }

    /**
     * Stores the fingerprints of an attempt; a repeated run replaces them.
     * @param job the job being run, which must still hold its claim
     * @param algorithmVersion algorithm that produced them
     * @param effectiveTokens tokens left after the starter
     * @param serialized the fingerprints as JSON
     * @param at when they were computed
     * @throws LostClaimException when the job no longer holds its claim
     */
    @Transactional
    public void saveFingerprints(Job job, String algorithmVersion, int effectiveTokens, String serialized,
            Instant at) {
        requireClaim(job);
        jdbc.update("DELETE FROM attempt_similarity_fingerprints WHERE attempt_id = ? AND algorithm_version = ?",
                job.attemptId(), algorithmVersion);
        jdbc.update("""
                INSERT INTO attempt_similarity_fingerprints (attempt_id, algorithm_version, organization_id,
                    challenge_id, variant_id, effective_tokens, fingerprints, computed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, job.attemptId(), algorithmVersion, job.organizationId(), job.challengeId(), job.variantId(),
                effectiveTokens, serialized, Timestamp.from(at));
    }

    /**
     * Drops the fingerprints and every pair of an attempt for an algorithm version, when a run finds nothing of it
     * to compare. The caller rebuilds the cohort afterwards, since the class lost a member.
     * @param job the job being run, which must still hold its claim
     * @param algorithmVersion algorithm version
     * @throws LostClaimException when the job no longer holds its claim
     */
    @Transactional
    public void forgetAttempt(Job job, String algorithmVersion) {
        requireClaim(job);
        jdbc.update("""
                DELETE FROM attempt_similarity_pairs
                WHERE algorithm_version = ? AND organization_id = ? AND (attempt_a_id = ? OR attempt_b_id = ?)
                """, algorithmVersion, job.organizationId(), job.attemptId(), job.attemptId());
        jdbc.update("""
                DELETE FROM attempt_similarity_fingerprints
                WHERE attempt_id = ? AND algorithm_version = ? AND organization_id = ?
                """, job.attemptId(), algorithmVersion, job.organizationId());
    }

    /**
     * Reads the serialized fingerprints of every attempt of the variant in the cohort of the job's attempt, its own
     * included, inside one organization, with the student of each. Pairs are only ever read inside one cohort, so
     * the class is the cohort.
     * @param job the job being run
     * @param algorithmVersion algorithm version to compare with
     * @return attempt, student and JSON of every attempt of the cohort, in attempt order
     */
    public List<SerializedFingerprints> findCohort(Job job, String algorithmVersion) {
        return jdbc.query("""
                SELECT f.attempt_id, a.student_id, f.effective_tokens, f.fingerprints
                  FROM attempt_similarity_fingerprints f
                  JOIN attempts a ON a.attempt_id = f.attempt_id AND a.organization_id = f.organization_id
                  JOIN attempts own ON own.attempt_id = ? AND own.organization_id = f.organization_id
                WHERE f.organization_id = ? AND f.variant_id = ? AND f.algorithm_version = ? AND
                """ + SAME_COHORT + " ORDER BY f.attempt_id", (row, number) -> new SerializedFingerprints(
                row.getString("attempt_id"), row.getString("student_id"), row.getInt("effective_tokens"),
                row.getString("fingerprints")), job.attemptId(), job.organizationId(), job.variantId(),
                algorithmVersion);
    }

    /**
     * A stored fingerprint set before it is decoded.
     *
     * @param attemptId the attempt
     * @param studentId its student, null when unknown
     * @param effectiveTokens tokens left after the starter
     * @param json the fingerprints as JSON
     */
    public record SerializedFingerprints(String attemptId, String studentId, int effectiveTokens, String json) {
    }

    /**
     * Reads the fragments already stored for the pairs of the cohort of the job's attempt, so a pair whose fragments
     * did not change keeps its snippets without reading Git again.
     * @param job the job being run
     * @param algorithmVersion algorithm version
     * @return the stored fragments JSON by pair key, see {@link #pairKey}
     */
    public Map<String, String> findCohortFragments(Job job, String algorithmVersion) {
        Map<String, String> fragments = new HashMap<>();
        jdbc.query("""
                SELECT p.attempt_a_id, p.attempt_b_id, p.matched_fragments::text AS fragments
                  FROM attempt_similarity_pairs p
                  JOIN attempts a ON a.attempt_id = p.attempt_a_id
                  JOIN attempts own ON own.attempt_id = ?
                WHERE p.organization_id = ? AND p.variant_id = ? AND p.algorithm_version = ? AND
                """ + SAME_COHORT, (RowCallbackHandler) row -> fragments.put(
                pairKey(row.getString("attempt_a_id"), row.getString("attempt_b_id")), row.getString("fragments")),
                job.attemptId(), job.organizationId(), job.variantId(), algorithmVersion);
        return fragments;
    }

    /**
     * The key of a pair, the same whichever side comes first.
     * @param one an attempt
     * @param other the other attempt
     * @return the smaller id, a separator and the larger id
     */
    public static String pairKey(String one, String other) {
        return one.compareTo(other) < 0 ? one + "|" + other : other + "|" + one;
    }

    /**
     * Replaces every pair of the cohort of the job's attempt for an algorithm version in one transaction, so a rerun
     * is idempotent and a pair that no longer reaches the threshold disappears. The job must still hold its claim,
     * checked under the lock of its row, so two jobs never rewrite one cohort together. Every pair must come with
     * its smaller id first: its fragments are written from that side, so a pair in the other order is refused
     * instead of being swapped without its fragments.
     * @param job the job being run, which must still hold its claim
     * @param algorithmVersion algorithm version
     * @param pairs the pairs to store, each with the smaller id first
     * @param at when they were computed
     * @throws LostClaimException when the job no longer holds its claim
     * @throws IllegalArgumentException when a pair does not come with its smaller id first
     */
    @Transactional
    public void replaceCohortPairs(Job job, String algorithmVersion, List<CohortPair> pairs, Instant at) {
        requireClaim(job);
        for (CohortPair pair : pairs) {
            if (pair.firstAttemptId().compareTo(pair.secondAttemptId()) >= 0) {
                throw new IllegalArgumentException("A similarity pair must come with its smaller attempt id first");
            }
        }
        jdbc.update("""
                DELETE FROM attempt_similarity_pairs p USING attempts a, attempts own
                WHERE a.attempt_id = p.attempt_a_id AND own.attempt_id = ?
                  AND p.algorithm_version = ? AND p.organization_id = ? AND p.variant_id = ? AND
                """ + SAME_COHORT, job.attemptId(), algorithmVersion, job.organizationId(), job.variantId());
        for (CohortPair pair : pairs) {
            jdbc.update("""
                    INSERT INTO attempt_similarity_pairs (organization_id, challenge_id, variant_id, attempt_a_id,
                        attempt_b_id, score, matched_fragments, algorithm_version, computed_at)
                    VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                    """, job.organizationId(), job.challengeId(), job.variantId(), pair.firstAttemptId(),
                    pair.secondAttemptId(), pair.score(), pair.fragmentsJson(), algorithmVersion, Timestamp.from(at));
        }
    }

    /**
     * A pair of a cohort ready to be stored.
     *
     * @param firstAttemptId the attempt with the smaller id
     * @param secondAttemptId the attempt with the larger id
     * @param score the similarity
     * @param fragmentsJson the matched fragments as JSON, written from the side of the smaller attempt id
     */
    public record CohortPair(String firstAttemptId, String secondAttemptId, double score, String fragmentsJson) {
    }

    private void requireClaim(Job job) {
        List<String> held = jdbc.query("""
                SELECT attempt_id FROM attempt_similarity_jobs
                WHERE attempt_id = ? AND status = 'CLAIMED' AND claimed_at = ? FOR UPDATE
                """, (row, number) -> row.getString("attempt_id"), job.attemptId(), Timestamp.from(job.claimedAt()));
        if (held.isEmpty()) {
            throw new LostClaimException(job.attemptId());
        }
    }
}
