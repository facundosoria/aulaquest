package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionCandidateJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionChangeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRefJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRecoveryJpaRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real PostgreSQL verification of the shared template CAS: the partial unique
 * pending index, token fencing, immutable multi-ref history, candidate-based
 * crash recovery and the explicit post-quiescence path. H2 cannot prove the
 * conditional uniqueness or the triggers.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TemplateWriteCoordinatorService.class, TemplateWriteRecoveryService.class,
        AuthoringGitProperties.class, TemplateWriteCoordinatorPostgresTest.TransactionConfiguration.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TemplateWriteCoordinatorPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TemplateWriteCoordinatorPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String CHALLENGE = "challenge-1";
    private static final String MAIN = "refs/heads/main";
    private static final String DEV = "refs/heads/dev";
    private static final String TESTS = "refs/heads/tests";
    private static final String OLD_MAIN = "a".repeat(40);
    private static final String OLD_DEV = "b".repeat(40);
    private static final String NEW_MAIN = "c".repeat(40);
    private static final String NEW_TESTS = "d".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private ChallengeTemplateVersionJpaRepository versions;

    @Autowired
    private ChallengeTemplateVersionRefJpaRepository refs;

    @Autowired
    private ChallengeTemplateVersionChangeJpaRepository changes;

    @Autowired
    private ChallengeTemplateVersionCandidateJpaRepository candidates;

    @Autowired
    private ChallengeTemplateVersionRecoveryJpaRepository evidence;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private TemplateWriteCoordinatorService coordinator;

    @Autowired
    private TemplateWriteRecoveryService recovery;

    @Autowired
    private MutableRefReader reader;

    @BeforeEach
    void setUp() {
        seedChallenge();
        coordinator.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        recovery.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        reader.refs = new TemplateRefMap(Map.of(MAIN, OLD_MAIN, DEV, OLD_DEV));
    }

    @AfterEach
    void clean() {
        jdbc.execute("truncate table challenge_template_version_recovery, challenge_template_version_candidate, "
                + "challenge_template_version_change, challenge_template_version_ref, "
                + "challenge_template_version, practical_challenges, challenge_types, profiles, languages cascade");
    }

    @Test
    void twoConcurrentAcquireInstancesHaveExactlyOneWinner() throws Exception {
        TemplateWriteCoordinatorService other = new TemplateWriteCoordinatorService(versions, refs, changes,
                candidates, evidence, challenges, new TransactionTemplate(transactions),
                new AuthoringGitProperties(), event -> { });
        other.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> first = () -> tryAcquire(other, "op-1", TemplateVersionSource.WEB);
            Callable<Boolean> second = () -> tryAcquire(coordinator, "op-2", TemplateVersionSource.WEB);
            List<Future<Boolean>> results = executor.invokeAll(List.of(first, second), 10, TimeUnit.SECONDS);
            long winners = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    winners++;
                }
            }
            assertThat(winners).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void aCandidateCrashIsRecoveredOnceAsAcceptedWithTheFullMap() {
        TemplateWriteLease lease = acquired("web-1");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        coordinator.recordCandidate(lease, MAIN, NEW_MAIN);
        reader.refs = new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV));
        advanceClock();

        recovery.reconcile(CHALLENGE);
        recovery.reconcile(CHALLENGE);

        TemplateVersion latest = coordinator.latestAccepted(CHALLENGE).orElseThrow();
        assertThat(latest.state()).isEqualTo(TemplateVersionState.ACCEPTED);
        assertThat(latest.refs().refs()).containsEntry(MAIN, NEW_MAIN).containsEntry(DEV, OLD_DEV);
        assertThat(coordinator.history(CHALLENGE, 100)).filteredOn(v -> v.state() == TemplateVersionState.ACCEPTED)
                .hasSize(2);
        assertThat(challenges.findById(CHALLENGE).orElseThrow().getVersionCommitSha()).isEqualTo(NEW_MAIN);
    }

    @Test
    void anUnpublishedChallengeStillAcceptsAWebWrite() {
        TemplateWriteLease lease = acquired("web-unpublished");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        reader.refs = new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV));

        coordinator.complete(lease, new TemplateWriteCompletion(reader.refs, true));

        assertThat(coordinator.latestAccepted(CHALLENGE).orElseThrow().operationId()).isEqualTo("web-unpublished");
        assertThat(challenges.findById(CHALLENGE).orElseThrow().getVersionCommitSha()).isEqualTo(NEW_MAIN);
    }

    @Test
    void aDefinitiveGitRefusalReleasesTheGuardWithoutAnAcceptedVersion() {
        TemplateWriteLease lease = coordinator.acquire(CHALLENGE, "git-rejected", TemplateVersionSource.GIT);
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(new TemplateRefChange(
                MAIN, OLD_MAIN, NEW_MAIN, TemplateRefChangeKind.UPDATE)));

        coordinator.fail(lease, "UPSTREAM_UNPACK_FAILED");
        coordinator.fail(lease, "UPSTREAM_UNPACK_FAILED");

        TemplateVersion failed = coordinator.find(CHALLENGE, "git-rejected").orElseThrow();
        assertThat(failed.state()).isEqualTo(TemplateVersionState.FAILED);
        assertThat(failed.sequence()).isZero();
        assertThat(coordinator.latestAccepted(CHALLENGE).orElseThrow().operationId()).startsWith("baseline:");
        assertThat(coordinator.acquire(CHALLENGE, "git-retry", TemplateVersionSource.GIT)).isNotNull();
    }

    @Test
    void aCrashBeforeUpstreamNeedsQuiescenceEvidenceAndConsumesNoSequence() {
        TemplateWriteLease lease = acquired("web-2");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        reader.refs = new TemplateRefMap(Map.of(MAIN, OLD_MAIN, DEV, OLD_DEV));
        advanceClock();

        recovery.reconcile(CHALLENGE);
        assertThat(coordinator.find(CHALLENGE, "web-2").orElseThrow().state())
                .isEqualTo(TemplateVersionState.PENDING);
        assertThatThrownBy(() -> coordinator.acquire(CHALLENGE, "web-3", TemplateVersionSource.WEB))
                .isInstanceOf(TemplateWriteRecoveryException.class);

        recovery.reconcileAfterQuiescence(CHALLENGE, "web-2", "operator-1", "process killed, upstream idle");
        recovery.reconcileAfterQuiescence(CHALLENGE, "web-2", "operator-1", "process killed, upstream idle");

        TemplateVersion failed = coordinator.find(CHALLENGE, "web-2").orElseThrow();
        assertThat(failed.state()).isEqualTo(TemplateVersionState.FAILED);
        assertThat(failed.sequence()).isZero();
        assertThat(evidence.findById(lease.versionId())).isPresent();
        assertThat(coordinator.latestAccepted(CHALLENGE).orElseThrow().operationId())
                .startsWith("baseline:");
    }

    @Test
    void aDefinitivePartialAfterQuiescenceIsImmutableAndFaithful() {
        TemplateWriteLease lease = acquired("web-4");
        plan(lease, Map.of(MAIN, OLD_MAIN, TESTS, TemplateRef.ZERO_SHA),
                List.of(content(MAIN, OLD_MAIN), content(TESTS, TemplateRef.ZERO_SHA)));
        coordinator.recordCandidate(lease, MAIN, NEW_MAIN);
        coordinator.recordCandidate(lease, TESTS, NEW_TESTS);
        reader.refs = new TemplateRefMap(Map.of(MAIN, OLD_MAIN, DEV, OLD_DEV, TESTS, NEW_TESTS));
        advanceClock();

        recovery.reconcile(CHALLENGE);
        assertThat(coordinator.find(CHALLENGE, "web-4").orElseThrow().state())
                .isEqualTo(TemplateVersionState.PENDING);
        recovery.reconcileAfterQuiescence(CHALLENGE, "web-4", "operator-1", "writer stopped");
        recovery.reconcileAfterQuiescence(CHALLENGE, "web-4", "operator-1", "writer stopped");

        TemplateVersion partial = coordinator.find(CHALLENGE, "web-4").orElseThrow();
        assertThat(partial.state()).isEqualTo(TemplateVersionState.PARTIAL);
        assertThat(partial.refs().refs())
                .containsEntry(MAIN, OLD_MAIN).containsEntry(TESTS, NEW_TESTS);
        assertThat(challenges.findById(CHALLENGE).orElseThrow().getTestsVersionCommitSha()).isEqualTo(NEW_TESTS);
        assertThatThrownBy(() -> jdbc.update("update challenge_template_version_ref set ref_name = ref_name "
                + "where version_id = ?", partial.id())).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("insert into challenge_template_version_ref "
                + "(version_id, ref_key, ref_name, commit_sha) values (?, repeat('e', 64), 'refs/heads/late', ?)",
                partial.id(), "f".repeat(40))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("delete from challenge_template_version where version_id = ?",
                partial.id())).isInstanceOf(RuntimeException.class);
    }

    @Test
    void aGitValidRefLongerThanBtreeBudgetRoundTripsThroughPostgres() {
        String longRef = "refs/heads/feature/" + java.util.stream.IntStream.range(0, 600)
                .mapToObj(index -> Integer.toHexString(index * 7919 + 17)).collect(java.util.stream.Collectors
                        .joining("/")) + "/branch";
        String candidate = "e".repeat(40);
        TemplateWriteLease lease = acquired("web-long");
        plan(lease, Map.of(longRef, TemplateRef.ZERO_SHA),
                List.of(new TemplateRefChange(longRef, TemplateRef.ZERO_SHA, null,
                        TemplateRefChangeKind.CONTENT)));
        coordinator.recordCandidate(lease, longRef, candidate);
        reader.refs = new TemplateRefMap(Map.of(MAIN, OLD_MAIN, DEV, OLD_DEV, longRef, candidate));

        coordinator.complete(lease, new TemplateWriteCompletion(reader.refs, false));

        TemplateVersion latest = coordinator.latestAccepted(CHALLENGE).orElseThrow();
        assertThat(latest.refs().contains(longRef)).isTrue();
        assertThat(jdbc.queryForObject("select length(ref_name) from challenge_template_version_ref "
                + "where version_id = ? and ref_key = ?", Integer.class, latest.id(),
                TemplateRef.digest(longRef))).isGreaterThan(255);
    }

    @Test
    void certificationCommitsInItsOwnTransactionAfterAnOuterRollback() {
        TransactionTemplate outer = new TransactionTemplate(transactions);
        outer.executeWithoutResult(status -> {
            challenges.certifySanitizedTemplateCommitSha(CHALLENGE, OLD_MAIN);
            status.setRollbackOnly();
        });

        assertThat(challenges.findById(CHALLENGE).orElseThrow().getSanitizedTemplateCommitSha())
                .isEqualTo(OLD_MAIN);
    }

    @Test
    void anInvalidCertificationCandidateStaysUncertified() {
        assertThat(challenges.certifySanitizedTemplateCommitSha(CHALLENGE, NEW_MAIN)).isZero();
        assertThat(challenges.findById(CHALLENGE).orElseThrow().getSanitizedTemplateCommitSha()).isNull();
    }

    @Test
    void aStaleObservedBaseIsRejectedBeforeJournaling() {
        TemplateWriteLease lease = acquired("web-5");
        Map<String, String> required = Map.of(MAIN, OLD_MAIN);
        assertThatThrownBy(() -> coordinator.plan(lease, new TemplateWriteIntent(
                new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV)), required,
                List.of(content(MAIN, OLD_MAIN)))))
                .isInstanceOf(TemplateRefConflictException.class);
        assertThat(changes.findByVersionIdOrderByRefNameAsc(lease.versionId())).isEmpty();
    }

    @Test
    void aWebWriterAndAGitWriterHaveExactlyOneWinner() throws Exception {
        TemplateWriteCoordinatorService other = new TemplateWriteCoordinatorService(versions, refs, changes,
                candidates, evidence, challenges, new TransactionTemplate(transactions),
                new AuthoringGitProperties(), event -> { });
        other.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(winnerCount(other, TemplateVersionSource.WEB, coordinator, TemplateVersionSource.GIT))
                .isEqualTo(1);
    }

    @Test
    void twoGitWritersHaveExactlyOneWinner() throws Exception {
        TemplateWriteCoordinatorService other = new TemplateWriteCoordinatorService(versions, refs, changes,
                candidates, evidence, challenges, new TransactionTemplate(transactions),
                new AuthoringGitProperties(), event -> { });
        other.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(winnerCount(other, TemplateVersionSource.GIT, coordinator, TemplateVersionSource.GIT))
                .isEqualTo(1);
    }

    private long winnerCount(TemplateWriteCoordinatorService first, TemplateVersionSource firstSource,
            TemplateWriteCoordinatorService second, TemplateVersionSource secondSource) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = executor.invokeAll(List.of(
                    () -> tryAcquire(first, "op-a", firstSource),
                    () -> tryAcquire(second, "op-b", secondSource)), 10, TimeUnit.SECONDS);
            return results.stream().filter(result -> {
                try {
                    return result.get();
                } catch (Exception unavailable) {
                    return false;
                }
            }).count();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void aFinishedOperationReplaysItsStoredResultWithoutAcquiringAgain() {
        TemplateWriteLease lease = acquired("web-replay");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        coordinator.recordCandidate(lease, MAIN, NEW_MAIN);
        reader.refs = new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV));
        Instant committedAt = Instant.parse("2026-10-21T11:59:58Z");
        coordinator.complete(lease, new TemplateWriteCompletion(reader.refs, true, true,
                new TemplateOperationResult("hash-1", NEW_MAIN, committedAt)));

        TemplateOperationResult replay = coordinator.replay(CHALLENGE, "web-replay", "hash-1").orElseThrow();

        assertThat(replay.commitSha()).isEqualTo(NEW_MAIN);
        assertThat(replay.committedAt()).isEqualTo(committedAt);
        assertThat(coordinator.history(CHALLENGE, 100)).filteredOn(v -> v.state() == TemplateVersionState.ACCEPTED)
                .hasSize(2);
    }

    @Test
    void anOperationStillInFlightAnswersARetryableInFlightRefusal() {
        acquired("web-running");

        assertThatThrownBy(() -> coordinator.replay(CHALLENGE, "web-running", "hash-1"))
                .isInstanceOf(TemplateOperationInFlightException.class);
        assertThatThrownBy(() -> acquired("web-running")).isInstanceOf(TemplateOperationInFlightException.class);
    }

    @Test
    void aFinishedOperationRepeatedWithAnotherPayloadIsRefused() {
        TemplateWriteLease lease = acquired("web-other");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        coordinator.recordCandidate(lease, MAIN, NEW_MAIN);
        reader.refs = new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV));
        coordinator.complete(lease, new TemplateWriteCompletion(reader.refs, true, true,
                new TemplateOperationResult("hash-1", NEW_MAIN, NOW)));

        assertThatThrownBy(() -> coordinator.replay(CHALLENGE, "web-other", "hash-2"))
                .isInstanceOf(TemplateOperationPayloadMismatchException.class);
    }

    @Test
    void anOperationThatNeverRanHasNothingToReplay() {
        assertThat(coordinator.replay(CHALLENGE, "never-ran", "hash-1")).isEmpty();
    }

    @Test
    void anOperationWhoseFirstAttemptAnsweredAnErrorIsNotReplayedAsASuccess() {
        TemplateWriteLease lease = acquired("web-failed-after-write");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        coordinator.recordCandidate(lease, MAIN, NEW_MAIN);
        reader.refs = new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV));
        coordinator.complete(lease, new TemplateWriteCompletion(reader.refs, false, true,
                new TemplateOperationResult("hash-1", null, null)));

        assertThatThrownBy(() -> coordinator.replay(CHALLENGE, "web-failed-after-write", "hash-1"))
                .isInstanceOf(TemplateOperationNotCompletedException.class);
        assertThatThrownBy(() -> coordinator.replay(CHALLENGE, "web-failed-after-write", "hash-2"))
                .isInstanceOf(TemplateOperationPayloadMismatchException.class);
    }

    @Test
    void aVersionWrittenBeforeTheReplayColumnsReplaysFromItsRefsEvenWithAnotherPayload() {
        TemplateWriteLease lease = acquired("web-legacy");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        coordinator.recordCandidate(lease, MAIN, NEW_MAIN);
        reader.refs = new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV));
        coordinator.complete(lease, new TemplateWriteCompletion(reader.refs, true));

        TemplateOperationResult replay = coordinator.replay(CHALLENGE, "web-legacy", "any-other-hash").orElseThrow();

        assertThat(replay.payloadHash()).isNull();
        assertThat(replay.commitSha()).isEqualTo(NEW_MAIN);
    }

    @Test
    void twoIdenticalSimultaneousRequestsLetOneWriteAndAnswerTheOtherInFlight() throws Exception {
        TemplateWriteCoordinatorService other = new TemplateWriteCoordinatorService(versions, refs, changes,
                candidates, evidence, challenges, new TransactionTemplate(transactions),
                new AuthoringGitProperties(), event -> { });
        other.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Throwable>> results = new java.util.ArrayList<>();
            for (TemplateWriteCoordinatorService target : List.of(coordinator, other)) {
                results.add(executor.submit(() -> {
                    start.await();
                    try {
                        target.acquire(CHALLENGE, "same-op", TemplateVersionSource.WEB);
                        return null;
                    } catch (RuntimeException refused) {
                        return refused;
                    }
                }));
            }
            start.countDown();
            List<Throwable> refusals = new java.util.ArrayList<>();
            for (Future<Throwable> result : results) {
                Throwable refused = result.get(10, TimeUnit.SECONDS);
                if (refused != null) {
                    refusals.add(refused);
                }
            }
            assertThat(refusals).hasSize(1);
            assertThat(refusals.getFirst()).isInstanceOf(TemplateOperationInFlightException.class);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void aProvisionedTemplateSeedsOneSealedBaselineThatTheLedgerThenServes() {
        TemplateVersion baseline = coordinator.recordProvisionedBaseline(CHALLENGE, provisioned()).orElseThrow();

        assertThat(baseline.state()).isEqualTo(TemplateVersionState.ACCEPTED);
        assertThat(baseline.source()).isEqualTo(TemplateVersionSource.BASELINE);
        assertThat(baseline.refs()).isEqualTo(provisioned());
        assertThat(coordinator.latestAccepted(CHALLENGE).orElseThrow().id()).isEqualTo(baseline.id());
        assertThat(versions.findById(baseline.id()).orElseThrow().isSealed()).isTrue();
    }

    @Test
    void aRepeatedProvisioningBaselineReturnsTheExistingVersionWithoutAddingAnother() {
        TemplateVersion first = coordinator.recordProvisionedBaseline(CHALLENGE, provisioned()).orElseThrow();

        TemplateVersion second = coordinator.recordProvisionedBaseline(CHALLENGE, provisioned()).orElseThrow();

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(coordinator.history(CHALLENGE, 100)).hasSize(1);
    }

    @Test
    void anAuthoredAcceptedVersionIsNeverDuplicatedByTheProvisioningBaseline() {
        TemplateWriteLease lease = acquired("web-before-baseline");
        plan(lease, Map.of(MAIN, OLD_MAIN), List.of(content(MAIN, OLD_MAIN)));
        coordinator.recordCandidate(lease, MAIN, NEW_MAIN);
        reader.refs = new TemplateRefMap(Map.of(MAIN, NEW_MAIN, DEV, OLD_DEV));
        coordinator.complete(lease, new TemplateWriteCompletion(reader.refs, true));
        TemplateVersion authored = coordinator.latestAccepted(CHALLENGE).orElseThrow();
        int versionsBefore = coordinator.history(CHALLENGE, 100).size();

        TemplateVersion latest = coordinator.recordProvisionedBaseline(CHALLENGE, provisioned()).orElseThrow();

        assertThat(latest.id()).isEqualTo(authored.id());
        assertThat(coordinator.history(CHALLENGE, 100)).hasSize(versionsBefore);
    }

    @Test
    void aPendingWriteBlocksTheProvisioningBaselineWithoutCreatingAVersion() {
        acquired("web-pending");

        assertThat(coordinator.recordProvisionedBaseline(CHALLENGE, provisioned())).isEmpty();
        assertThat(coordinator.latestAccepted(CHALLENGE)).isEmpty();
        assertThat(coordinator.history(CHALLENGE, 100)).singleElement()
                .satisfies(version -> assertThat(version.state()).isEqualTo(TemplateVersionState.PENDING));
    }

    @Test
    void aProvisionedMapWithoutAMainBranchRecordsNothing() {
        TemplateRefMap testsOnly = new TemplateRefMap(Map.of(TESTS, NEW_TESTS));

        assertThat(coordinator.recordProvisionedBaseline(CHALLENGE, testsOnly)).isEmpty();
        assertThat(coordinator.history(CHALLENGE, 100)).isEmpty();
    }

    private static TemplateRefMap provisioned() {
        return new TemplateRefMap(Map.of(MAIN, NEW_MAIN, TESTS, NEW_TESTS));
    }

    private boolean tryAcquire(TemplateWriteCoordinatorService target, String operationId,
            TemplateVersionSource source) {
        try {
            target.acquire(CHALLENGE, operationId, source);
            return true;
        } catch (TemplateWriteBusyException | TemplateWriteRecoveryException expected) {
            return false;
        }
    }

    private void advanceClock() {
        Clock later = Clock.fixed(NOW.plusSeconds(600), ZoneOffset.UTC);
        coordinator.useClock(later);
        recovery.useClock(later);
    }

    private TemplateWriteLease acquired(String operationId) {
        return coordinator.acquire(CHALLENGE, operationId, TemplateVersionSource.WEB);
    }

    private void plan(TemplateWriteLease lease, Map<String, String> changes, List<TemplateRefChange> journal) {
        coordinator.plan(lease, new TemplateWriteIntent(reader.refs, changes, journal));
    }

    private static TemplateRefChange content(String ref, String oldSha) {
        return new TemplateRefChange(ref, oldSha, null, TemplateRefChangeKind.CONTENT);
    }

    private void seedChallenge() {
        jdbc.update("insert into languages (language_id, name) values ('lang-1', 'JAVA')");
        jdbc.update("insert into profiles (profile_id, name, language_id, version, is_active) "
                + "values ('profile-1', 'Java', 'lang-1', 1, true)");
        jdbc.update("insert into challenge_types (challenge_type_id, profile_id, modification_datetime, version, "
                + "is_active, allow_multifile) values ('type-1', 'profile-1', now(), 1, true, false)");
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, version_commit_sha, user_creator_id, creation_datetime, version, "
                + "provisioning_status, organization_id) values (?, 'challenge-1', 'type-1', 'statement', "
                + "'https://git.test/org/challenge', ?, 'professor-1', now(), 1, 'READY', ?)",
                CHALLENGE, OLD_MAIN, TEST_ORGANIZATION_ID);
    }

    @TestConfiguration
    static class TransactionConfiguration {

        @Bean
        TransactionTemplate transactionTemplate(PlatformTransactionManager transactions) {
            return new TransactionTemplate(transactions);
        }

        @Bean
        MutableRefReader templateRefReader() {
            return new MutableRefReader();
        }

    }

    private static final class MutableRefReader implements TemplateRefReader {

        private volatile TemplateRefMap refs = TemplateRefMap.empty();

        @Override
        public TemplateRefMap readBranchRefs(String challengeId) {
            return refs;
        }
    }
}
