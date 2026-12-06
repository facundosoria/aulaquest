package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlow;
import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus;
import ar.edu.utn.frc.tup.p4.repositories.CohortGitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.Completion;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.StartResult;
import ar.edu.utn.frc.tup.p4.services.courseCohort.GitInstallationFlowException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

@SpringBootTest
@Sql(statements = {
    "ALTER TABLE cohort_git_installation_flow ADD COLUMN IF NOT EXISTS pending_cohort_key UUID "
        + "GENERATED ALWAYS AS (CASE WHEN status = 'PENDING' THEN course_cohort_id ELSE NULL END)",
    "CREATE UNIQUE INDEX IF NOT EXISTS uq_cohort_git_installation_flow_pending_h2 "
        + "ON cohort_git_installation_flow (pending_cohort_key)"
})
class CohortGitInstallationFlowIntegrationTest {

    private static final String INSTALLATION_ID = "12345678";

    @Autowired
    private CohortGitInstallationFlowService service;

    @Autowired
    private CohortGitInstallationFlowRepository repository;

    @Autowired
    private GitInstallationStateCodec codec;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID cohortId;
    private UUID actorId;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        cohortId = UUID.randomUUID();
        actorId = UUID.randomUUID();
    }

    @AfterEach
    void tearDown() {
        repository.deleteAll();
    }

    @Test
    void persistsOnlyTheHashOfTheHighEntropyState() {
        StartResult started = service.start(cohortId, actorId);

        CohortGitInstallationFlow saved = repository.findById(started.flowId()).orElseThrow();

        assertThat(started.state()).hasSize(GitInstallationStateCodec.STATE_LENGTH);
        assertThat(saved.getStateHash()).isEqualTo(codec.hash(started.state()));
        assertThat(saved.getStateHash()).isNotEqualTo(started.state());
        assertThat(saved.getStateHash()).doesNotContain(started.state());
        assertThat(saved.getCourseCohortId()).isEqualTo(cohortId);
        assertThat(saved.getActorUserId()).isEqualTo(actorId);
        assertThat(saved.getProviderType()).isEqualTo(CohortGitInstallationFlowService.PROVIDER_TYPE);
        assertThat(saved.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(saved.getExpiresAt()).isCloseTo(started.expiresAt(), within(1, ChronoUnit.MICROS));
        assertThat(saved.getConsumedAt()).isNull();
    }

    @Test
    void startingAgainWhileAFlowIsPendingIsControlledAndKeepsItUsable() {
        StartResult first = service.start(cohortId, actorId);

        assertFailure(() -> service.start(cohortId, actorId), Reason.PENDING_FLOW_EXISTS);

        assertThat(repository.findById(first.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(service.complete(first.state(), INSTALLATION_ID).courseCohortId()).isEqualTo(cohortId);
    }

    @Test
    void startingFromAnotherActorDoesNotCancelThePendingFlow() {
        StartResult first = service.start(cohortId, actorId);

        assertFailure(() -> service.start(cohortId, UUID.randomUUID()), Reason.PENDING_FLOW_EXISTS);

        assertThat(repository.findById(first.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(service.complete(first.state(), INSTALLATION_ID).courseCohortId()).isEqualTo(cohortId);
    }

    @Test
    void anExpiredPendingFlowIsReplacedByANewStart() {
        StartResult expired = service.start(cohortId, actorId);
        CohortGitInstallationFlow pending = repository.findById(expired.flowId()).orElseThrow();
        repository.save(CohortGitInstallationFlow.builder()
                .id(pending.getId())
                .courseCohortId(pending.getCourseCohortId())
                .actorUserId(pending.getActorUserId())
                .providerType(pending.getProviderType())
                .stateHash(pending.getStateHash())
                .status(CohortGitInstallationFlowStatus.PENDING)
                .expiresAt(Instant.now().minusSeconds(1))
                .createdDatetime(pending.getCreatedDatetime())
                .lastUpdatedDatetime(pending.getLastUpdatedDatetime())
                .build());

        StartResult replacement = service.start(cohortId, actorId);

        assertThat(repository.findById(expired.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.CANCELLED);
        assertThat(repository.findById(replacement.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertFailure(() -> service.complete(expired.state(), INSTALLATION_ID), Reason.CANCELLED);
        assertThat(service.complete(replacement.state(), INSTALLATION_ID).courseCohortId()).isEqualTo(cohortId);
    }

    @Test
    void callbackCancellationConsumesThePendingFlowAndBlocksCompletion() {
        StartResult started = service.start(cohortId, actorId);

        service.cancelForCallback(started.state());

        CohortGitInstallationFlow cancelled = repository.findById(started.flowId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.CANCELLED);
        assertFailure(() -> service.complete(started.state(), INSTALLATION_ID), Reason.CANCELLED);
        assertFailure(() -> service.cancelForCallback(started.state()), Reason.CANCELLED);
    }

    @Test
    void callbackCancellationRejectsUnknownAndMalformedStates() {
        assertFailure(() -> service.cancelForCallback(codec.newState()), Reason.UNKNOWN_STATE);
        assertFailure(() -> service.cancelForCallback("not-a-state"), Reason.UNKNOWN_STATE);
    }

    @Test
    void consumesTheFlowExactlyOnceAndDerivesCohortAndActorFromTheRow() {
        StartResult started = service.start(cohortId, actorId);

        Completion completed = service.complete(started.state(), INSTALLATION_ID);

        assertThat(completed.flowId()).isEqualTo(started.flowId());
        assertThat(completed.courseCohortId()).isEqualTo(cohortId);
        assertThat(completed.actorUserId()).isEqualTo(actorId);
        assertThat(completed.providerType()).isEqualTo(CohortGitInstallationFlowService.PROVIDER_TYPE);
        assertThat(completed.installationId()).isEqualTo(INSTALLATION_ID);

        CohortGitInstallationFlow consumed = repository.findById(started.flowId()).orElseThrow();
        assertThat(consumed.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.CONSUMED);
        assertThat(consumed.getConsumedAt()).isNotNull();
        assertFailure(() -> service.complete(started.state(), INSTALLATION_ID), Reason.ALREADY_CONSUMED);
    }

    @Test
    void rejectsUnknownAndMalformedStates() {
        assertFailure(() -> service.complete(codec.newState(), INSTALLATION_ID), Reason.UNKNOWN_STATE);
        assertFailure(() -> service.complete("not-a-state", INSTALLATION_ID), Reason.UNKNOWN_STATE);
    }

    @Test
    void rejectsAnExpiredFlowWithoutConsumingIt() {
        StartResult started = service.start(cohortId, actorId);
        CohortGitInstallationFlow pending = repository.findById(started.flowId()).orElseThrow();
        repository.save(CohortGitInstallationFlow.builder()
                .id(pending.getId())
                .courseCohortId(pending.getCourseCohortId())
                .actorUserId(pending.getActorUserId())
                .providerType(pending.getProviderType())
                .stateHash(pending.getStateHash())
                .status(CohortGitInstallationFlowStatus.PENDING)
                .expiresAt(Instant.now().minusSeconds(1))
                .createdDatetime(pending.getCreatedDatetime())
                .lastUpdatedDatetime(pending.getLastUpdatedDatetime())
                .build());

        assertFailure(() -> service.complete(started.state(), INSTALLATION_ID), Reason.EXPIRED);

        CohortGitInstallationFlow unchanged = repository.findById(started.flowId()).orElseThrow();
        assertThat(unchanged.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(unchanged.getConsumedAt()).isNull();
    }

    @Test
    void cancelIsIdempotentAndBlocksCompletion() {
        StartResult started = service.start(cohortId, actorId);

        service.cancel(started.state(), actorId);

        CohortGitInstallationFlow cancelled = repository.findById(started.flowId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.CANCELLED);
        assertThatCode(() -> service.cancel(started.state(), actorId)).doesNotThrowAnyException();
        assertFailure(() -> service.complete(started.state(), INSTALLATION_ID), Reason.CANCELLED);
    }

    @Test
    void cancelByAnotherActorIsRejectedAndLeavesTheFlowUsable() {
        StartResult started = service.start(cohortId, actorId);
        UUID otherActor = UUID.randomUUID();

        assertFailure(() -> service.cancel(started.state(), otherActor), Reason.ACTOR_MISMATCH);

        assertThat(repository.findById(started.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(service.complete(started.state(), INSTALLATION_ID).courseCohortId()).isEqualTo(cohortId);
    }

    @Test
    void onlyOneConcurrentCompletionConsumesTheState() throws Exception {
        StartResult started = service.start(cohortId, actorId);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(() -> complete(started.state(), ready, go));
            Future<String> second = pool.submit(() -> complete(started.state(), ready, go));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", Reason.ALREADY_CONSUMED.name());
        } finally {
            pool.shutdownNow();
        }

        CohortGitInstallationFlow consumed = repository.findById(started.flowId()).orElseThrow();
        assertThat(consumed.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.CONSUMED);
        assertThat(consumed.getConsumedAt()).isNotNull();
    }

    @Test
    void onlyOneConcurrentStartCreatesAPendingFlowForTheCohort() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(() -> start(cohortId, actorId, ready, go));
            Future<String> second = pool.submit(() -> start(cohortId, UUID.randomUUID(), ready, go));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", Reason.PENDING_FLOW_EXISTS.name());
        } finally {
            pool.shutdownNow();
        }

        List<CohortGitInstallationFlow> pending = repository.findAll().stream()
                .filter(flow -> flow.getStatus() == CohortGitInstallationFlowStatus.PENDING)
                .toList();
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).getCourseCohortId()).isEqualTo(cohortId);
    }

    @Test
    void claimPersistsFirstPositiveIdAllowsSameIdAndGuardsDirectCompletion() {
        StartResult started = service.start(cohortId, actorId);
        service.claimVerification(started.state(), 12345678L);
        service.claimVerification(started.state(), 12345678L);
        CohortGitInstallationFlow pending = repository.findById(started.flowId()).orElseThrow();
        assertThat(pending.getVerificationInstallationId()).isEqualTo(12345678L);
        assertFailure(() -> service.claimVerification(started.state(), 87654321L), Reason.UNKNOWN_STATE);
        assertFailure(() -> service.complete(started.state(), "87654321"), Reason.UNKNOWN_STATE);
        assertThat(service.complete(started.state(), INSTALLATION_ID).installationId()).isEqualTo(INSTALLATION_ID);
    }

    @Test
    void claimRejectsInvalidIdsAndUnusableStates() {
        StartResult started = service.start(cohortId, actorId);
        assertFailure(() -> service.claimVerification(started.state(), 0L), Reason.INVALID_INSTALLATION);
        assertFailure(() -> service.claimVerification(started.state(), -1L), Reason.INVALID_INSTALLATION);
        assertFailure(() -> service.claimVerification("not-a-state", 1L), Reason.UNKNOWN_STATE);
        service.cancelForCallback(started.state());
        assertFailure(() -> service.claimVerification(started.state(), 1L), Reason.CANCELLED);
    }

    @Test
    void claimRejectedByExpiredCancelledOrConsumedStatePersistsNoInstallationId() {
        StartResult expiredStart = service.start(cohortId, actorId);
        expire(expiredStart.flowId());
        assertFailure(() -> service.claimVerification(expiredStart.state(), 11111111L), Reason.EXPIRED);
        assertThat(repository.findById(expiredStart.flowId()).orElseThrow()
                .getVerificationInstallationId()).isNull();

        UUID cancelledCohortId = UUID.randomUUID();
        StartResult cancelledStart = service.start(cancelledCohortId, actorId);
        service.cancelForCallback(cancelledStart.state());
        assertFailure(() -> service.claimVerification(cancelledStart.state(), 22222222L), Reason.CANCELLED);
        assertThat(repository.findById(cancelledStart.flowId()).orElseThrow()
                .getVerificationInstallationId()).isNull();

        UUID consumedCohortId = UUID.randomUUID();
        StartResult consumedStart = service.start(consumedCohortId, actorId);
        service.complete(consumedStart.state(), INSTALLATION_ID);
        assertFailure(() -> service.claimVerification(consumedStart.state(), 33333333L),
                Reason.ALREADY_CONSUMED);
        assertThat(repository.findById(consumedStart.flowId()).orElseThrow()
                .getVerificationInstallationId()).isNull();
    }

    @Test
    void differentIdsRacingForClaimHaveExactlyOneWinner() throws Exception {
        StartResult started = service.start(cohortId, actorId);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(() -> claim(started.state(), 12345678L, ready, go));
            Future<String> second = pool.submit(() -> claim(started.state(), 87654321L, ready, go));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", Reason.UNKNOWN_STATE.name());
        } finally {
            pool.shutdownNow();
        }
        CohortGitInstallationFlow pending = repository.findById(started.flowId()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(pending.getVerificationInstallationId())
                .isIn(12345678L, 87654321L);
        assertThat(pending.getConsumedAt()).isNull();
    }

    @Test
    void atomicConsumeChecksBindingEvenWhenCallerReadBeforeTheClaim() {
        StartResult started = service.start(cohortId, actorId);
        service.requirePending(started.state());
        service.claimVerification(started.state(), 12345678L);

        Integer consumed = new TransactionTemplate(transactionManager).execute(status ->
                repository.consumeIfPendingAndNotExpired(started.flowId(), Instant.now(), 87654321L));

        assertThat(consumed).isZero();
        assertThat(repository.findById(started.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(service.complete(started.state(), INSTALLATION_ID).installationId()).isEqualTo(INSTALLATION_ID);
    }

    @Test
    void unboundLegacyCallersCanStillCompleteWithAnOpaqueIdentifier() {
        StartResult started = service.start(cohortId, actorId);
        assertThat(service.complete(started.state(), "legacy-installation").installationId())
                .isEqualTo("legacy-installation");
    }

    private void expire(UUID flowId) {
        CohortGitInstallationFlow pending = repository.findById(flowId).orElseThrow();
        repository.save(CohortGitInstallationFlow.builder()
                .id(pending.getId())
                .courseCohortId(pending.getCourseCohortId())
                .actorUserId(pending.getActorUserId())
                .providerType(pending.getProviderType())
                .stateHash(pending.getStateHash())
                .status(CohortGitInstallationFlowStatus.PENDING)
                .expiresAt(Instant.now().minusSeconds(1))
                .createdDatetime(pending.getCreatedDatetime())
                .lastUpdatedDatetime(pending.getLastUpdatedDatetime())
                .build());
    }

    private String claim(String state, long installationId,
                         CountDownLatch ready, CountDownLatch go) throws InterruptedException {
        ready.countDown();
        go.await(5, TimeUnit.SECONDS);
        try {
            service.claimVerification(state, installationId);
            return "OK";
        } catch (GitInstallationFlowException exception) {
            return exception.getReason().name();
        }
    }

    private String complete(String state, CountDownLatch ready, CountDownLatch go) throws InterruptedException {
        ready.countDown();
        go.await(5, TimeUnit.SECONDS);
        try {
            service.complete(state, INSTALLATION_ID);
            return "OK";
        } catch (GitInstallationFlowException exception) {
            return exception.getReason().name();
        }
    }

    private String start(UUID targetCohortId, UUID targetActorId,
                         CountDownLatch ready, CountDownLatch go) throws InterruptedException {
        ready.countDown();
        go.await(5, TimeUnit.SECONDS);
        try {
            service.start(targetCohortId, targetActorId);
            return "OK";
        } catch (GitInstallationFlowException exception) {
            return exception.getReason().name();
        }
    }

    private void assertFailure(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable,
                               Reason reason) {
        assertThatThrownBy(callable)
                .isInstanceOf(GitInstallationFlowException.class)
                .satisfies(exception -> assertThat(((GitInstallationFlowException) exception).getReason())
                        .isEqualTo(reason));
    }
}
