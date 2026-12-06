package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestAiAuthorizationBackoff;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.CandidateRow;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V132 on real PostgreSQL: the tables, their checks and uniqueness, the claim that gives an item to exactly
 * one worker, the join with the re-correction row, and the query that decides which attempts can be run
 * again, including the organization of the challenge.
 */
@SpringJUnitConfig(RetestRepositoryPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class RetestRepositoryPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(RetestRepositoryPostgresTest.class);

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final String OLD_TESTS = "a".repeat(40);
    private static final String NEW_TESTS = "b".repeat(40);
    private static final String SUBMITTED = "c".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    @Autowired
    private RetestRepository repository;
    @Autowired
    private JdbcTemplate jdbc;

    private String challenge;

    @BeforeEach
    void seedChallenge() {
        jdbc.update("DELETE FROM challenge_retest_items");
        jdbc.update("DELETE FROM attempt_regrade_profiles");
        jdbc.update("DELETE FROM attempt_regrade_references");
        jdbc.update("DELETE FROM refactoring_baselines");
        jdbc.update("DELETE FROM attempt_template_bindings");
        jdbc.update("DELETE FROM bug_fix_baselines");
        jdbc.update("DELETE FROM attempt_regrade_plan_evidence");
        jdbc.update("DELETE FROM engine_corrections");
        jdbc.update("DELETE FROM grading_plan_run_items");
        jdbc.update("DELETE FROM grading_plan_publications");
        jdbc.update("DELETE FROM grading_plan_runs");
        jdbc.update("DELETE FROM grading_plan_attempt_pins");
        jdbc.update("DELETE FROM grading_plan_versions");
        jdbc.update("DELETE FROM challenge_retest_batches");
        jdbc.update("DELETE FROM attempt_regrades");
        challenge = seedChallenge(ORGANIZATION);
    }

    @Test
    void migrationCreatesTheTablesAndLetsARetestHaveNoReview() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('challenge_retest_batches') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('challenge_retest_items') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns"
                + " WHERE table_name = 'attempt_regrades' AND column_name = 'code_review_id'", String.class))
                .isEqualTo("YES");
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns"
                + " WHERE table_name = 'challenge_retest_items' AND column_name = 'organization_id'", String.class))
                .isEqualTo("NO");
    }

    @Test
    void aGradeRevisionAppendedByARetestNamesItsOrigin() {
        jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision, previous_quality,"
                + " quality, reason, performed_by, confirmed_at, correction_id, origin) VALUES (?, 'attempt-retest',"
                + " 2, 50.00, 80.00, 'retest', 'professor-1', now(), ?, 'RETEST')", UUID.randomUUID(),
                UUID.randomUUID());

        assertThat(jdbc.queryForObject("SELECT origin FROM attempt_grade_adjustments"
                + " WHERE attempt_id = 'attempt-retest'", String.class)).isEqualTo("RETEST");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision,"
                + " quality, reason, performed_by, confirmed_at, correction_id, origin) VALUES (?, 'attempt-unknown',"
                + " 2, 80.00, 'unknown', 'professor-1', now(), ?, 'UNKNOWN')", UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision,"
                + " quality, reason, performed_by, confirmed_at, correction_id, origin, recalculation_id) VALUES (?,"
                + " 'attempt-retest-recalc', 2, 80.00, 'retest', 'professor-1', now(), ?, 'RETEST', ?)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))
                .as("a retest names no recalculation").isInstanceOf(DataAccessException.class);
    }

    @Test
    void aBatchAndItsItemsRoundTrip() {
        RetestBatch batch = batch("key-1");
        repository.insertBatch(batch);
        repository.insertItems(List.of(RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, new BigDecimal("60.00"), 1),
                RetestItem.skipped(batch, "attempt-b", RetestGradingKind.ENGINE, RetestReasonCode.ADJUSTED_BY_PROFESSOR)));

        assertThat(repository.findBatch(challenge, batch.batchId())).contains(batch);
        assertThat(repository.findBatchById(batch.batchId())).contains(batch);
        assertThat(repository.findBatchByKey(challenge, "key-1")).contains(batch);
        assertThat(repository.findBatches(challenge)).containsExactly(batch);
        List<RetestItemView> items = repository.findItems(batch.batchId());
        assertThat(items).extracting(view -> view.item().attemptId()).containsExactly("attempt-a", "attempt-b");
        assertThat(items.get(0).item().previousQuality()).isEqualByComparingTo("60.00");
        assertThat(items.get(1).item().reasonCode()).isEqualTo(RetestReasonCode.ADJUSTED_BY_PROFESSOR);
        assertThat(repository.findBatch("another-challenge", batch.batchId())).isEmpty();
    }

    @Test
    void theSameKeyOrTheSameAttemptCannotBeStoredTwiceInAChallengeOrBatch() {
        RetestBatch batch = batch("key-dup");
        repository.insertBatch(batch);
        assertThatThrownBy(() -> repository.insertBatch(batch("key-dup"))).isInstanceOf(DataAccessException.class);
        repository.insertItems(List.of(RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1)));
        assertThatThrownBy(() -> repository.insertItems(List.of(RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1)))).isInstanceOf(DataAccessException.class);
    }

    @Test
    void anItemIsGivenToExactlyOneWorkerAndAStaleClaimGoesBackToTheQueue() {
        RetestBatch batch = batch("key-claim");
        repository.insertBatch(batch);
        repository.insertItems(List.of(RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1),
                RetestItem.queued(batch, "attempt-b", RetestGradingKind.ENGINE, BigDecimal.TEN, 1)));

        assertThat(repository.claimQueued(5, NOW)).hasSize(2);
        assertThat(repository.claimQueued(5, NOW)).isEmpty();
        assertThat(repository.releaseStaleClaims(NOW.minusSeconds(60))).isZero();
        assertThat(repository.releaseStaleClaims(NOW.plusSeconds(60))).isEqualTo(2);
        assertThat(repository.claimQueued(1, NOW)).hasSize(1);
    }

    @Test
    void aClaimedItemIsLinkedToItsRunAndTheJoinReadsTheOutcomeOfThatRun() {
        RetestBatch batch = batch("key-run");
        repository.insertBatch(batch);
        RetestItem queued = RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, new BigDecimal("40.00"), 1);
        repository.insertItems(List.of(queued));
        repository.claimQueued(5, NOW);
        UUID regrade = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, code_review_id, submitted_sha,"
                + " applied_comment_ids, status, quality, requested_by, requested_at, completed_at)"
                + " VALUES (?, 'attempt-a', NULL, ?, '', 'COMPLETED', 90.00, 'professor-1', now(), now())",
                regrade, SUBMITTED);

        assertThat(repository.markDispatched(queued.itemId(), regrade)).isTrue();
        assertThat(repository.markDispatched(queued.itemId(), regrade)).isFalse();

        RetestItemView view = repository.findItems(batch.batchId()).get(0);
        assertThat(view.item().status()).isEqualTo(RetestItemStatus.DISPATCHED);
        assertThat(view.regradeStatus()).isEqualTo(RegradeStatus.COMPLETED);
        assertThat(view.proposedQuality()).isEqualByComparingTo("90.00");
    }

    @Test
    void onlyThePendingRunsOfABatchThatWaitedTooLongAreDeclaredLost() {
        RetestBatch batch = batch("key-lost");
        repository.insertBatch(batch);
        RetestItem item = RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        repository.insertItems(List.of(item));
        repository.claimQueued(5, NOW);
        UUID late = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        insertPendingRun(late, "attempt-a", NOW.minusSeconds(3600));
        insertPendingRun(recent, "attempt-b", NOW.minusSeconds(10));
        insertPendingRun(foreign, "attempt-c", NOW.minusSeconds(7200));
        repository.markDispatched(item.itemId(), late);

        assertThat(repository.markLostRuns(NOW.minusSeconds(1800), NOW)).isEqualTo(1);

        assertThat(runState(late)).isEqualTo("ERROR/RESULT_LOST");
        assertThat(runState(recent)).isEqualTo("PENDING/null");
        assertThat(runState(foreign)).isEqualTo("PENDING/null");
        assertThat(repository.markLostRuns(NOW.minusSeconds(1800), NOW)).isZero();
    }

    @Test
    void anItemMovesOnlyFromTheStateTheCallerSawAndABatchIsConfirmedOnce() {
        RetestBatch batch = batch("key-move");
        repository.insertBatch(batch);
        RetestItem queued = RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        repository.insertItems(List.of(queued));

        assertThat(repository.move(queued.itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.APPLIED, null,
                null)).isFalse();
        assertThat(repository.move(queued.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.FAILED,
                RetestReasonCode.DISPATCH_FAILED, null)).isTrue();
        assertThat(repository.confirm(batch.batchId(), "professor-1", NOW)).isTrue();
        assertThat(repository.confirm(batch.batchId(), "professor-2", NOW)).isFalse();
        assertThat(repository.findBatchById(batch.batchId()).orElseThrow().confirmedBy()).isEqualTo("professor-1");
    }

    @Test
    void theEndOfAnOpenBatchIsAnnouncedOnceAndNeverAfterItIsConfirmed() {
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns"
                + " WHERE table_name = 'challenge_retest_batches' AND column_name = 'finished_notified_at'",
                String.class)).isEqualTo("YES");
        RetestBatch batch = batch("key-notice");
        RetestBatch confirmed = batch("key-notice-confirmed");
        repository.insertBatch(batch);
        repository.insertBatch(confirmed);
        repository.confirm(confirmed.batchId(), "professor-1", NOW);

        assertThat(repository.findBatchesToAnnounce()).extracting(RetestBatch::batchId)
                .containsExactly(batch.batchId());
        assertThat(repository.markFinishedNotified(batch.batchId(), NOW)).isTrue();
        assertThat(repository.markFinishedNotified(batch.batchId(), NOW)).isFalse();
        assertThat(repository.markFinishedNotified(confirmed.batchId(), NOW)).isFalse();
        assertThat(repository.findBatchesToAnnounce()).isEmpty();
    }

    @Test
    void aBatchWithAnAttemptStillQueuedIsNotLookedAtForItsAnnouncement() {
        RetestBatch batch = batch("key-notice-queued");
        repository.insertBatch(batch);
        repository.insertItems(List.of(RetestItem.queued(batch, "attempt-q", RetestGradingKind.ENGINE,
                BigDecimal.TEN, 1)));

        assertThat(repository.findBatchesToAnnounce()).extracting(RetestBatch::batchId)
                .doesNotContain(batch.batchId());
    }

    @Test
    void theWorkerBacksOffFromAnAIAuthorizationThatFailsAndGivesUpAtTheCeiling() {
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns"
                + " WHERE table_name = 'challenge_retest_items' AND column_name = 'ai_authorization_attempts'",
                String.class)).isEqualTo("0");
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, challenge, "b".repeat(40), "reason",
                "professor-1", NOW, "key-ai-backoff", "hash", RetestLlmPolicy.REINFER_CHANGED,
                RetestRubricMode.PINNED, null, null);
        repository.insertBatch(batch);
        RetestItem item = RetestItem.queued(batch, "attempt-ai", RetestGradingKind.PLAN, BigDecimal.TEN, 1);
        repository.insertItems(List.of(item));
        jdbc.update("UPDATE challenge_retest_items SET status = 'DISPATCHED' WHERE item_id = ?", item.itemId());

        assertThat(repository.findBatchesAwaitingAi(NOW)).extracting(RetestBatch::batchId)
                .contains(batch.batchId());
        assertThat(repository.findItemsDueForAiAuthorization(batch.batchId(), NOW)).containsExactly(item.itemId());

        assertThat(repository.recordAiAuthorizationFailure(item.itemId(), NOW)).isEqualTo(1);
        assertThat(repository.findItemsDueForAiAuthorization(batch.batchId(), NOW)).isEmpty();
        assertThat(repository.findBatchesAwaitingAi(NOW)).extracting(RetestBatch::batchId)
                .doesNotContain(batch.batchId());
        assertThat(repository.findItemsDueForAiAuthorization(batch.batchId(), NOW.plusSeconds(30)))
                .containsExactly(item.itemId());

        for (int failure = 2; failure <= RetestAiAuthorizationBackoff.MAX_ATTEMPTS; failure++) {
            repository.recordAiAuthorizationFailure(item.itemId(), NOW);
        }
        assertThat(repository.findItemsDueForAiAuthorization(batch.batchId(), NOW.plusSeconds(86_400))).isEmpty();
    }

    @Test
    void candidatesCarryTheFactsThatDecideWhetherAnAttemptCanBeRunAgain() {
        String graded = seedAttempt(challenge, ORGANIZATION, true);
        jdbc.update("INSERT INTO attempt_published_grades (attempt_id, status, quality, correction_id, published_at)"
                + " VALUES (?, 'COMPLETED', 70.00, ?, now())", graded, UUID.randomUUID());
        jdbc.update("INSERT INTO sandbox_dispatch_pins (attempt_id, profile_id, source_repo, source_sha, tests_repo,"
                + " tests_sha, tests_path, pinned_at) VALUES (?, 'profile', 'org/src', ?, 'org/tests', ?, 'tests',"
                + " now())", graded, SUBMITTED, OLD_TESTS);
        String adjusted = seedAttempt(challenge, ORGANIZATION, true);
        jdbc.update("INSERT INTO attempt_published_grades (attempt_id, status, quality, correction_id, published_at)"
                + " VALUES (?, 'COMPLETED', 50.00, ?, now())", adjusted, UUID.randomUUID());
        jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision, previous_quality,"
                + " quality, reason, performed_by, confirmed_at, correction_id)"
                + " VALUES (?, ?, 2, 50.00, 80.00, 'by hand', 'professor-1', now(), ?)", UUID.randomUUID(),
                adjusted, UUID.randomUUID());
        String retested = seedAttempt(challenge, ORGANIZATION, true);
        jdbc.update("INSERT INTO attempt_published_grades (attempt_id, status, quality, correction_id, published_at)"
                + " VALUES (?, 'COMPLETED', 50.00, ?, now())", retested, UUID.randomUUID());
        UUID retestAdjustment = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision, previous_quality,"
                + " quality, reason, performed_by, confirmed_at, correction_id)"
                + " VALUES (?, ?, 2, 50.00, 90.00, 'retest', 'professor-1', now(), ?)", retestAdjustment,
                retested, UUID.randomUUID());
        RetestBatch earlier = batch("key-earlier");
        repository.insertBatch(earlier);
        repository.insertItems(List.of(RetestItem.queued(earlier, retested, RetestGradingKind.ENGINE,
                new BigDecimal("50.00"), 1)));
        jdbc.update("UPDATE challenge_retest_items SET adjustment_id = ? WHERE attempt_id = ?", retestAdjustment,
                retested);
        String ungraded = seedAttempt(challenge, ORGANIZATION, true);
        seedAttempt(challenge, ORGANIZATION, false);
        String foreign = seedAttempt(seedChallenge(OTHER_ORGANIZATION), OTHER_ORGANIZATION, true);

        List<CandidateRow> rows = repository.findCandidateRows(challenge, ORGANIZATION, NEW_TESTS);

        assertThat(rows).extracting(CandidateRow::attemptId).containsExactlyInAnyOrder(graded, adjusted, retested, ungraded)
                .doesNotContain(foreign);
        CandidateRow gradedRow = row(rows, graded);
        assertThat(gradedRow.testsShaUsed()).isEqualTo(OLD_TESTS);
        assertThat(gradedRow.attemptOrdinal()).isEqualTo(1);
        assertThat(gradedRow.submittedAt()).isEqualTo(NOW);
        assertThat(gradedRow.publishedQuality()).isEqualByComparingTo("70.00");
        assertThat(gradedRow.adjustedRevision()).isNull();
        assertThat(gradedRow.gradingEvaluator()).isEqualTo("INTERNAL");
        assertThat(gradedRow.answerSource()).isEqualTo("GIT");
        assertThat(gradedRow.planPinned()).isFalse();
        CandidateRow adjustedRow = row(rows, adjusted);
        assertThat(adjustedRow.adjustedRevision()).isEqualTo(2);
        assertThat(adjustedRow.adjustedQuality()).isEqualByComparingTo("80.00");
        assertThat(adjustedRow.professorAdjusted()).isTrue();
        CandidateRow retestedRow = row(rows, retested);
        assertThat(retestedRow.adjustedRevision()).isEqualTo(2);
        assertThat(retestedRow.retestAdjusted()).isTrue();
        assertThat(retestedRow.professorAdjusted()).isFalse();
        CandidateRow ungradedRow = row(rows, ungraded);
        assertThat(ungradedRow.publishedQuality()).isNull();
        assertThat(ungradedRow.testsShaUsed()).isNull();
        assertThat(repository.findCandidateRows(challenge, OTHER_ORGANIZATION, NEW_TESTS)).isEmpty();
    }

    @Test
    void aConfirmedRetestMarksTheTestsItRanWithAsTheOnesTheAttemptWasGradedAgainst() {
        String retested = seedAttempt(challenge, ORGANIZATION, true);
        String earlierOld = seedAttempt(challenge, ORGANIZATION, true);
        String excluded = seedAttempt(challenge, ORGANIZATION, true);
        String openOnly = seedAttempt(challenge, ORGANIZATION, true);
        for (String attempt : List.of(retested, earlierOld, excluded, openOnly)) {
            jdbc.update("INSERT INTO sandbox_dispatch_pins (attempt_id, profile_id, source_repo, source_sha,"
                    + " tests_repo, tests_sha, tests_path, pinned_at) VALUES (?, 'profile', 'org/src', ?, 'org/tests', ?,"
                    + " 'tests', now())", attempt, SUBMITTED, OLD_TESTS);
        }
        RetestBatch before = new RetestBatch(UUID.randomUUID(), ORGANIZATION, challenge, OLD_TESTS, "old tests",
                "professor-1", NOW.minusSeconds(600), "key-old-tests", "h".repeat(64), RetestLlmPolicy.KEEP,
                RetestRubricMode.PINNED, null, null);
        RetestBatch current = batch("key-current-tests");
        RetestBatch open = batch("key-open-tests");
        repository.insertBatch(before);
        repository.insertBatch(current);
        repository.insertBatch(open);
        RetestItem oldApplied = RetestItem.queued(before, earlierOld, RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem applied = RetestItem.queued(current, retested, RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem newerApplied = RetestItem.queued(current, earlierOld, RetestGradingKind.ENGINE, BigDecimal.TEN, 2);
        RetestItem leftOut = RetestItem.queued(current, excluded, RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem unanswered = RetestItem.queued(open, openOnly, RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        repository.insertItems(List.of(oldApplied));
        repository.insertItems(List.of(applied, newerApplied, leftOut));
        repository.insertItems(List.of(unanswered));
        repository.move(oldApplied.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.APPLIED, null, null);
        repository.move(applied.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.APPLIED, null, null);
        repository.move(newerApplied.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.APPLIED, null, null);
        repository.move(leftOut.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.EXCLUDED, null, null);
        repository.move(unanswered.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.UNCHANGED, null, null);
        repository.confirm(before.batchId(), "professor-1", NOW.minusSeconds(600));
        repository.confirm(current.batchId(), "professor-1", NOW);

        List<CandidateRow> rows = repository.findCandidateRows(challenge, ORGANIZATION, NEW_TESTS);

        assertThat(row(rows, retested).testsShaUsed())
                .as("the confirmed retest ran with the current tests").isEqualTo(NEW_TESTS);
        assertThat(row(rows, earlierOld).testsShaUsed())
                .as("the newest confirmed retest wins over the older one").isEqualTo(NEW_TESTS);
        assertThat(row(rows, excluded).testsShaUsed())
                .as("an excluded item was not graded with those tests").isEqualTo(OLD_TESTS);
        assertThat(row(rows, openOnly).testsShaUsed())
                .as("an open batch has not graded anything").isEqualTo(OLD_TESTS);
    }

    @Test
    void anItemCarriesTheOrdinalAndSubmissionInstantOfItsAttempt() {
        String attempt = seedAttempt(challenge, ORGANIZATION, true);
        RetestBatch batch = batch("key-item-attempt");
        repository.insertBatch(batch);
        RetestItem item = RetestItem.queued(batch, attempt, RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        repository.insertItems(List.of(item));

        RetestItemView view = repository.findItems(batch.batchId()).get(0);

        assertThat(view.attemptOrdinal()).isEqualTo(1);
        assertThat(view.submittedAt()).isEqualTo(NOW);
    }

    @Test
    void theOriginalPlanOfAnAttemptIsReadWithItsDocumentItsRunAndTheScoreOfEachCriterion() {
        String attempt = seedAttempt(challenge, ORGANIZATION, true);
        UUID version = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        seedPlan(attempt, version, run);

        var facts = repository.findPlanFacts(attempt);
        assertThat(facts).isPresent();
        assertThat(facts.get().runId()).isEqualTo(run);
        assertThat(facts.get().documentContent()).isEqualTo("{\"plan\":true}");
        assertThat(repository.findPlanDocument(attempt)).contains("{\"plan\":true}");
        assertThat(repository.findPlanRunItems(run)).extracting(item -> item.itemId() + "=" + item.state()
                + "=" + (item.score() == null ? "none" : item.score().stripTrailingZeros().toPlainString()))
                .containsExactlyInAnyOrder("correctness=EVALUATED=100", "design=EVALUATED=80",
                        "naming=NOT_APPLICABLE=none");
        assertThat(repository.findPlanFacts(seedAttempt(challenge, ORGANIZATION, true))).isEmpty();
        assertThat(repository.findPlanDocument("missing")).isEmpty();
    }

    @Test
    void theMeasurementsOfARunAreStoredOnceAndReadBack() {
        UUID regrade = UUID.randomUUID();
        insertPendingRun(regrade, "attempt-a", NOW);

        assertThat(repository.insertPlanEvidence(regrade, "{\"correctness\":{\"state\":\"EVALUATED\"}}", NOW))
                .isTrue();
        assertThat(repository.insertPlanEvidence(regrade, "{\"other\":1}", NOW)).isFalse();

        assertThat(repository.findPlanEvidence(regrade)).contains("{\"correctness\":{\"state\":\"EVALUATED\"}}");
        assertThat(repository.findPlanEvidence(UUID.randomUUID())).isEmpty();
    }

    @Test
    void theTypeGateOfARunIsStoredOnceAndOnlyAfterItsMeasurements() {
        UUID regrade = UUID.randomUUID();
        insertPendingRun(regrade, "attempt-gate", NOW);

        assertThat(repository.recordPlanEvidenceTypeGate(regrade, false)).as("no evidence row yet").isFalse();
        assertThat(repository.findPlanEvidenceTypeGate(regrade)).isEmpty();
        repository.insertPlanEvidence(regrade, "{}", NOW);
        assertThat(repository.findPlanEvidenceTypeGate(regrade)).as("no gate recorded").isEmpty();

        assertThat(repository.recordPlanEvidenceTypeGate(regrade, false)).isTrue();
        assertThat(repository.recordPlanEvidenceTypeGate(regrade, true)).as("write once").isFalse();
        assertThat(repository.findPlanEvidenceTypeGate(regrade)).contains(false);
    }

    @Test
    void anItemCountsAsARevisionAsSoonAsItsGradeWasAppendedEvenIfItsBatchIsNotSettled() {
        RetestBatch confirmed = batch("key-rev-1");
        RetestBatch open = batch("key-rev-2");
        repository.insertBatch(confirmed);
        repository.insertBatch(open);
        RetestItem applied = RetestItem.queued(confirmed, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem unchanged = RetestItem.queued(confirmed, "attempt-b", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem notYetConfirmed = RetestItem.queued(open, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 2);
        repository.insertItems(List.of(applied, unchanged));
        repository.insertItems(List.of(notYetConfirmed));
        repository.move(applied.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.APPLIED, null,
                adjustment("attempt-a", 2, NOW.minusSeconds(60)));
        repository.move(unchanged.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.UNCHANGED, null, null);
        repository.move(notYetConfirmed.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.APPLIED, null,
                adjustment("attempt-a", 3, NOW));
        repository.confirm(confirmed.batchId(), "professor-1", NOW);

        var revisions = repository.findAppliedReviews("attempt-a");

        assertThat(revisions).isPresent();
        assertThat(revisions.get().total()).isEqualTo(2);
        assertThat(revisions.get().latest()).isEqualTo(NOW);
        assertThat(repository.findAppliedReviews("attempt-b")).isEmpty();
        assertThat(repository.findAppliedReviews("missing")).isEmpty();
    }

    @Test
    void theNewestCorrectionOfAnAttemptTellsWhetherItIsStillBeingEvaluated() {
        String evaluating = seedAttempt(challenge, ORGANIZATION, true);
        seedCorrection(evaluating, "ERROR", null, NOW.minusSeconds(600));
        seedCorrection(evaluating, "PARTIAL", null, NOW);
        String failed = seedAttempt(challenge, ORGANIZATION, true);
        seedCorrection(failed, "ERROR", null, NOW);
        String never = seedAttempt(challenge, ORGANIZATION, true);

        List<CandidateRow> rows = repository.findCandidateRows(challenge, ORGANIZATION, NEW_TESTS);

        assertThat(row(rows, evaluating).latestCorrectionStatus()).isEqualTo("PARTIAL");
        assertThat(row(rows, failed).latestCorrectionStatus()).isEqualTo("ERROR");
        assertThat(row(rows, never).latestCorrectionStatus()).isNull();
    }

    @Test
    void anItemThatGivesAFirstGradeReadsTheStateAndTheQualityOfItsCorrection() {
        RetestBatch batch = batch("key-first");
        repository.insertBatch(batch);
        RetestItem first = RetestItem.queuedFirst(batch, "attempt-a");
        repository.insertItems(List.of(first));
        repository.claimQueued(5, NOW);
        UUID correction = seedCorrection("attempt-a", "COMPLETED", "77.00", NOW);

        assertThat(repository.markDispatchedFirst(first.itemId(), correction)).isTrue();
        assertThat(repository.markDispatchedFirst(first.itemId(), correction)).isFalse();

        RetestItemView view = repository.findItems(batch.batchId()).get(0);
        assertThat(view.item().gradingKind()).isEqualTo(RetestGradingKind.FIRST);
        assertThat(view.item().correctionId()).isEqualTo(correction);
        assertThat(view.item().previousQuality()).isNull();
        assertThat(view.correctionStatus()).isEqualTo("COMPLETED");
        assertThat(view.proposedQuality()).isEqualByComparingTo("77.00");
        assertThat(view.isFirstGraded()).isTrue();
    }

    @Test
    void aBugFixingAttemptKnowsWhetherABaselineIsReadyForItsTemplateAndTheCurrentTests() {
        String ready = seedAttempt(challenge, ORGANIZATION, true);
        String otherTests = seedAttempt(challenge, ORGANIZATION, true);
        String notReady = seedAttempt(challenge, ORGANIZATION, true);
        String unbound = seedAttempt(challenge, ORGANIZATION, true);
        seedBinding(ready, "t".repeat(40));
        seedBinding(otherTests, "u".repeat(40));
        seedBinding(notReady, "v".repeat(40));
        seedBaseline("t".repeat(40), NEW_TESTS, "READY");
        seedBaseline("u".repeat(40), OLD_TESTS, "READY");
        seedBaseline("v".repeat(40), NEW_TESTS, "PENDING");

        List<CandidateRow> rows = repository.findCandidateRows(challenge, ORGANIZATION, NEW_TESTS);

        assertThat(row(rows, ready).bugFixBaselineReady()).isTrue();
        assertThat(row(rows, otherTests).bugFixBaselineReady()).isFalse();
        assertThat(row(rows, notReady).bugFixBaselineReady()).isFalse();
        assertThat(row(rows, unbound).bugFixBaselineReady()).isFalse();
    }

    @Test
    void aRefactoringAttemptMatchesItsBaselineByTheSourceHashWhenTheBaselineHasOneAndByTheTemplateOtherwise() {
        String byHash = seedAttempt(challenge, ORGANIZATION, true);
        String byTemplate = seedAttempt(challenge, ORGANIZATION, true);
        String neither = seedAttempt(challenge, ORGANIZATION, true);
        seedBinding(byHash, "t".repeat(40), "s".repeat(64));
        seedBinding(byTemplate, "u".repeat(40), null);
        seedBinding(neither, "v".repeat(40), "x".repeat(64));
        seedRefactoringBaseline("other-template", NEW_TESTS, "s".repeat(64));
        seedRefactoringBaseline("u".repeat(40), NEW_TESTS, null);

        List<CandidateRow> rows = repository.findCandidateRows(challenge, ORGANIZATION, NEW_TESTS);

        assertThat(row(rows, byHash).refactoringBaselineReady()).isTrue();
        assertThat(row(rows, byTemplate).refactoringBaselineReady()).isTrue();
        assertThat(row(rows, neither).refactoringBaselineReady()).isFalse();
        assertThat(row(rows, byHash).bugFixBaselineReady()).isFalse();
    }

    @Test
    void theReferencesOfARetestRunAreKeptApartByKind() {
        UUID regrade = UUID.randomUUID();
        insertPendingRun(regrade, "attempt-a", NOW);
        var references = new ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences(
                "t".repeat(40), NEW_TESTS, UUID.randomUUID().toString());

        repository.insertRefactoringReferences(regrade, references);

        assertThat(repository.findRefactoringReferences(regrade)).contains(references);
        assertThat(repository.findBugFixReferences(regrade)).isEmpty();
        assertThat(repository.findRefactoringReferences(UUID.randomUUID())).isEmpty();
    }

    @Test
    void aBatchRemembersWhichRubricItGradesWith() {
        RetestBatch current = new RetestBatch(UUID.randomUUID(), ORGANIZATION, challenge, NEW_TESTS, "rubric",
                "professor-1", NOW, "key-rubric", "h".repeat(64), RetestLlmPolicy.KEEP, RetestRubricMode.CURRENT, null,
                null);
        repository.insertBatch(current);

        assertThat(repository.findBatchById(current.batchId()).orElseThrow().rubricMode())
                .isEqualTo(RetestRubricMode.CURRENT);
    }

    @Test
    void anAttemptKnowsWhetherTheRubricOfTheChallengeChangedSinceItStarted() {
        UUID oldProfile = UUID.randomUUID();
        UUID newProfile = UUID.randomUUID();
        String changed = seedAttempt(challenge, ORGANIZATION, true);
        String same = seedAttempt(challenge, ORGANIZATION, true);
        String unpinned = seedAttempt(challenge, ORGANIZATION, true);
        setProfiles(challenge, newProfile);
        setProfile(changed, oldProfile);
        setProfile(same, newProfile);

        List<CandidateRow> rows = repository.findCandidateRows(challenge, ORGANIZATION, NEW_TESTS);

        assertThat(row(rows, changed).profileChanged()).isTrue();
        assertThat(row(rows, same).profileChanged()).isFalse();
        assertThat(row(rows, unpinned).profileChanged()).isFalse();
    }

    @Test
    void theRubricOfARetestRunIsStoredOnceAndReadBack() {
        UUID regrade = UUID.randomUUID();
        insertPendingRun(regrade, "attempt-a", NOW);
        UUID profile = UUID.randomUUID();

        repository.insertProfile(regrade, profile);
        repository.insertProfile(regrade, UUID.randomUUID());

        assertThat(repository.findProfile(regrade)).contains(profile);
        assertThat(repository.findProfile(UUID.randomUUID())).isEmpty();
    }

    @Test
    void theLatestAppliedBatchTellsWhetherItGradedWithTheCurrentRubric() {
        RetestBatch pinned = batch("key-old");
        RetestBatch current = new RetestBatch(UUID.randomUUID(), ORGANIZATION, challenge, NEW_TESTS, "rubric",
                "professor-1", NOW, "key-new", "h".repeat(64), RetestLlmPolicy.KEEP, RetestRubricMode.CURRENT, null,
                null);
        repository.insertBatch(pinned);
        repository.insertBatch(current);
        RetestItem first = RetestItem.queued(pinned, "attempt-z", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem second = RetestItem.queued(current, "attempt-z", RetestGradingKind.ENGINE, BigDecimal.TEN, 2);
        repository.insertItems(List.of(first));
        repository.insertItems(List.of(second));
        repository.move(first.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.APPLIED, null,
                adjustment("attempt-z", 2, NOW.minusSeconds(600)));
        repository.confirm(pinned.batchId(), "professor-1", NOW.minusSeconds(600));
        assertThat(repository.findAppliedReviews("attempt-z").orElseThrow().rubricChanged()).isFalse();

        repository.move(second.itemId(), RetestItemStatus.QUEUED, RetestItemStatus.APPLIED, null,
                adjustment("attempt-z", 3, NOW));
        repository.confirm(current.batchId(), "professor-1", NOW);

        var revisions = repository.findAppliedReviews("attempt-z").orElseThrow();
        assertThat(revisions.total()).isEqualTo(2);
        assertThat(revisions.rubricChanged()).isTrue();
    }

    @Test
    void theReferencesOfARetestRunAreStoredOnceAndReadBack() {
        UUID regrade = UUID.randomUUID();
        insertPendingRun(regrade, "attempt-a", NOW);
        var references = new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences("t".repeat(40),
                NEW_TESTS, UUID.randomUUID().toString());
        var other = new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences("u".repeat(40),
                OLD_TESTS, UUID.randomUUID().toString());

        repository.insertBugFixReferences(regrade, references);
        repository.insertBugFixReferences(regrade, other);

        assertThat(repository.findBugFixReferences(regrade)).contains(references);
        assertThat(repository.findBugFixReferences(UUID.randomUUID())).isEmpty();
    }

    @Test
    void theCohortOfAnAttemptIsReadOnlyWhenItRetainedOne() {
        String withCohort = seedAttempt(challenge, ORGANIZATION, true);
        jdbc.update("UPDATE attempts SET course_cohort_id = 'cohort-1' WHERE attempt_id = ?", withCohort);
        String without = seedAttempt(challenge, ORGANIZATION, true);

        assertThat(repository.findCohort(withCohort)).contains("cohort-1");
        assertThat(repository.findCohort(without)).isEmpty();
        assertThat(repository.findCohort("missing")).isEmpty();
    }

    @Test
    void theSandboxFactsOfARunAreStoredWithItsMeasurementsAndReadBack() {
        UUID regrade = UUID.randomUUID();
        insertPendingRun(regrade, "attempt-a", NOW);
        jdbc.update("UPDATE attempt_regrades SET sandbox_execution_id = 'sandbox-9' WHERE regrade_id = ?", regrade);

        assertThat(repository.insertPlanEvidence(regrade, "{}", new RetestRepository.SandboxFacts(5, 3, 1), NOW))
                .isTrue();

        var recorded = repository.findSandboxFacts(regrade).orElseThrow();
        assertThat(recorded.sandboxExecutionId()).isEqualTo("sandbox-9");
        assertThat(recorded.facts()).isEqualTo(new RetestRepository.SandboxFacts(5, 3, 1));
        UUID local = UUID.randomUUID();
        insertPendingRun(local, "attempt-b", NOW);
        repository.insertPlanEvidence(local, "{}", new RetestRepository.SandboxFacts(2, 2, 0), NOW);
        assertThat(repository.findSandboxFacts(local).orElseThrow().sandboxExecutionId())
                .as("a local run has no sandbox execution, so a stand-in names it").isEqualTo("retest-" + local);
        UUID without = UUID.randomUUID();
        insertPendingRun(without, "attempt-c", NOW);
        repository.insertPlanEvidence(without, "{}", NOW);
        assertThat(repository.findSandboxFacts(without)).as("measurements without facts have nothing to compare")
                .isEmpty();
    }

    @Test
    void theSpendOfAReinferenceIsAuthorizedOnceForAnItem() {
        RetestBatch batch = batch("key-ai");
        repository.insertBatch(batch);
        RetestItem item = RetestItem.queued(batch, "attempt-a", RetestGradingKind.PLAN, BigDecimal.TEN, 1);
        repository.insertItems(List.of(item));
        UUID run = UUID.randomUUID();
        seedRetestRun(run, "attempt-ai", UUID.randomUUID(), UUID.randomUUID());

        assertThat(repository.markAiAuthorized(item.itemId(), run, "professor-1", NOW)).isTrue();
        assertThat(repository.markAiAuthorized(item.itemId(), UUID.randomUUID(), "professor-2", NOW)).isFalse();

        RetestItem stored = repository.findItems(batch.batchId()).stream()
                .filter(view -> view.item().itemId().equals(item.itemId())).findFirst().orElseThrow().item();
        assertThat(stored.planRunId()).isEqualTo(run);
        assertThat(stored.aiAuthorized()).isTrue();
    }

    @Test
    void anAttemptHasOneOriginalRunAndAnyNumberOfRetestRunsEachForItsOwnReCorrection() {
        UUID version = UUID.randomUUID();
        UUID original = UUID.randomUUID();
        seedPlan("attempt-runs", version, original);
        UUID firstRegrade = UUID.randomUUID();
        UUID secondRegrade = UUID.randomUUID();
        insertPendingRun(firstRegrade, "attempt-runs", NOW);
        insertPendingRun(secondRegrade, "attempt-runs", NOW);

        insertRun(UUID.randomUUID(), "attempt-runs", version, "RETEST", original, firstRegrade);
        insertRun(UUID.randomUUID(), "attempt-runs", version, "RETEST", original, secondRegrade);

        assertThatThrownBy(() -> insertRun(UUID.randomUUID(), "attempt-runs", version, "ORIGINAL", null, null))
                .as("a second original run of the attempt").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRun(UUID.randomUUID(), "attempt-runs", version, "RETEST", original,
                firstRegrade)).as("a second run for the same re-correction").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRun(UUID.randomUUID(), "attempt-runs", version, "RETEST", null, null))
                .as("a retest run that corrects nothing").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRun(UUID.randomUUID(), "attempt-runs", version, "ORIGINAL", original, null))
                .as("an original run that corrects another one").isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_runs WHERE attempt_id = 'attempt-runs'",
                Integer.class)).isEqualTo(3);
    }

    private void seedRetestRun(UUID run, String attempt, UUID version, UUID original) {
        seedPlan(attempt, version, original);
        UUID regrade = UUID.randomUUID();
        insertPendingRun(regrade, attempt, NOW);
        insertRun(run, attempt, version, "RETEST", original, regrade);
    }

    private void insertRun(UUID run, String attempt, UUID version, String kind, UUID corrects, UUID regrade) {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (java.sql.Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                try {
                    statement.execute("INSERT INTO grading_plan_runs (run_id, attempt_id, plan_version_id,"
                            + " execution_id, submitted_sha, state, created_at, kind, corrects_run_id,"
                            + " retest_regrade_id) VALUES ('" + run + "', '" + attempt + "', '" + version + "', '"
                            + UUID.randomUUID() + "', '" + SUBMITTED + "', 'RUNNING', now(), '" + kind + "', "
                            + (corrects == null ? "NULL" : "'" + corrects + "'") + ", "
                            + (regrade == null ? "NULL" : "'" + regrade + "'") + ")");
                } finally {
                    statement.execute("SET session_replication_role = DEFAULT");
                }
            }
            return null;
        });
    }

    /** Seeds a published plan with the foreign keys off for this connection: only the shape of the rows matters. */
    private void seedPlan(String attempt, UUID version, UUID run) {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (java.sql.Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                statement.execute("INSERT INTO grading_plan_versions (plan_version_id, challenge_id, version,"
                        + " document_content, content_hash, adapter_policy_version, created_by, created_at)"
                        + " VALUES ('" + version + "', '" + challenge + "', 1, '{\"plan\":true}', '" + "h".repeat(64)
                        + "', 'v1', 'professor-1', now())");
                statement.execute("INSERT INTO grading_plan_attempt_pins (attempt_id, challenge_id, plan_version_id,"
                        + " created_at) VALUES ('" + attempt + "', '" + challenge + "', '" + version + "', now())");
                statement.execute("INSERT INTO grading_plan_runs (run_id, attempt_id, plan_version_id, execution_id,"
                        + " submitted_sha, state, created_at) VALUES ('" + run + "', '" + attempt + "', '" + version
                        + "', '" + UUID.randomUUID() + "', '" + SUBMITTED + "', 'PUBLISHED', now())");
                statement.execute("INSERT INTO grading_plan_publications (run_id, attempt_id, plan_version_id,"
                        + " automatic_grade, result_content, published_at) VALUES ('" + run + "', '" + attempt
                        + "', '" + version + "', 88.00, '{}', now())");
                for (String[] item : new String[][] {{"correctness", "EVALUATED", "100"},
                        {"design", "EVALUATED", "80"}, {"naming", "NOT_APPLICABLE", null}}) {
                    statement.execute("INSERT INTO grading_plan_run_items (operation_id, run_id, plan_version_id,"
                            + " item_id, state, score) VALUES ('" + UUID.randomUUID() + "', '" + run + "', '"
                            + version + "', '" + item[0] + "', '" + item[1] + "', " + item[2] + ")");
                }
                statement.execute("SET session_replication_role = DEFAULT");
            }
            return null;
        });
    }

    /** Seeds a correction with the foreign keys off for this connection: only its state and quality matter. */
    private UUID seedCorrection(String attempt, String status, String quality, Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (java.sql.Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                statement.execute("INSERT INTO engine_corrections (engine_correction_id, attempt_id,"
                        + " evaluation_profile_id, status, quality, creation_datetime) VALUES ('" + id + "', '"
                        + attempt + "', '" + UUID.randomUUID() + "', '" + status + "', " + quality + ", '"
                        + java.sql.Timestamp.from(createdAt) + "')");
                statement.execute("SET session_replication_role = DEFAULT");
            }
            return null;
        });
        return id;
    }

    /** Binds an attempt to the template it started from, with the foreign keys off: only the commit matters. */
    private void seedBinding(String attempt, String templateSha) {
        seedBinding(attempt, templateSha, null);
    }

    private void seedBinding(String attempt, String templateSha, String sourceHash) {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (java.sql.Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                statement.execute("INSERT INTO attempt_template_bindings (attempt_id, template_repository,"
                        + " template_commit_sha, workspace_commit_sha, tree_sha, statement_hash, verified_at)"
                        + " VALUES ('" + attempt + "', 'org/template', '" + templateSha + "', '" + SUBMITTED + "', '"
                        + SUBMITTED + "', '" + "h".repeat(64) + "', now())");
                if (sourceHash != null) {
                    statement.execute("UPDATE attempt_template_bindings SET refactoring_source_hash = '" + sourceHash
                            + "' WHERE attempt_id = '" + attempt + "'");
                }
                statement.execute("SET session_replication_role = DEFAULT");
            }
            return null;
        });
    }

    private void seedRefactoringBaseline(String templateSha, String testsSha, String sourceHash) {
        jdbc.update("INSERT INTO refactoring_baselines (baseline_id, challenge_id, template_commit_sha,"
                + " tests_commit_sha, status, requested_at, source_hash) VALUES (?, ?, ?, ?, 'READY', now(), ?)",
                UUID.randomUUID(), challenge, templateSha, testsSha, sourceHash);
    }

    private void setProfiles(String challengeId, UUID profile) {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (java.sql.Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                statement.execute("UPDATE practical_challenges SET evaluation_profile_id = '" + profile
                        + "' WHERE practical_challenge_id = '" + challengeId + "'");
                statement.execute("SET session_replication_role = DEFAULT");
            }
            return null;
        });
    }

    private void setProfile(String attempt, UUID profile) {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (java.sql.Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                statement.execute("UPDATE attempts SET evaluation_profile_id = '" + profile
                        + "' WHERE attempt_id = '" + attempt + "'");
                statement.execute("SET session_replication_role = DEFAULT");
            }
            return null;
        });
    }

    private void seedBaseline(String templateSha, String testsSha, String status) {
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, template_commit_sha, tests_commit_sha,"
                + " status, requested_at) VALUES (?, ?, ?, ?, ?, now())", UUID.randomUUID(), challenge, templateSha,
                testsSha, status);
    }

    private void insertPendingRun(UUID regrade, String attempt, Instant requestedAt) {
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, code_review_id, submitted_sha,"
                + " applied_comment_ids, status, requested_by, requested_at)"
                + " VALUES (?, ?, NULL, ?, '', 'PENDING', 'professor-1', ?)", regrade, attempt, SUBMITTED,
                java.sql.Timestamp.from(requestedAt));
    }

    private String runState(UUID regrade) {
        return jdbc.queryForObject("SELECT status || '/' || COALESCE(error_reason, 'null') FROM attempt_regrades"
                + " WHERE regrade_id = ?", String.class, regrade);
    }

    private UUID adjustment(String attemptId, int revision, Instant confirmedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision, previous_quality,"
                + " quality, reason, performed_by, confirmed_at, correction_id)"
                + " VALUES (?, ?, ?, 50.00, 80.00, 'retest', 'professor-1', ?, ?)", id, attemptId, revision,
                java.sql.Timestamp.from(confirmedAt), UUID.randomUUID());
        return id;
    }

    private static CandidateRow row(List<CandidateRow> rows, String attemptId) {
        return rows.stream().filter(candidate -> candidate.attemptId().equals(attemptId)).findFirst().orElseThrow();
    }

    private RetestBatch batch(String key) {
        return new RetestBatch(UUID.randomUUID(), ORGANIZATION, challenge, NEW_TESTS, "fixed test 3", "professor-1", NOW, key, "h".repeat(64), RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, null, null);
    }

    private String seedChallenge(UUID organization) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,tests_version_commit_sha,creation_datetime,version,"
                + "organization_id) VALUES (?, ?, 'test', 'https://example.invalid', 'sha', ?, now(), 1, ?)", id,
                type, NEW_TESTS, organization);
        return id;
    }

    private String seedAttempt(String challengeId, UUID organization, boolean submitted) {
        String attempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime,"
                + " grading_mode, organization_id, submitted_sha, attempt_ordinal, submission_datetime)"
                + " VALUES (?, ?, 'https://example.invalid/attempt', now(), 'AUTOMATIC', ?, ?, 1, ?)", attempt,
                challengeId, organization, submitted ? SUBMITTED : null,
                submitted ? java.sql.Timestamp.from(NOW) : null);
        return attempt;
    }

    @Configuration
    static class Config {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        RetestRepository repository(JdbcTemplate template) {
            return new RetestRepository(template);
        }
    }
}
