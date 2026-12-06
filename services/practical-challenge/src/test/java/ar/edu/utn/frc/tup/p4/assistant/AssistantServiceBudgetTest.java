package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The per-attempt turn budget (steps are only a metric): counting, rejection, replay and the serialized last slot. */
class AssistantServiceBudgetTest {

    private static AssistantKit kit(String policy, Integer maxTurns) {
        AssistantKit kit = AssistantKit.of(policy);
        kit.useAttempt(maxTurns);
        return kit;
    }

    private static String continuation(String question) {
        return "{\"model\":\"tpi-assistant\",\"stream\":false,\"messages\":[{\"role\":\"system\",\"content\":\"s\"},"
                + "{\"role\":\"user\",\"content\":" + AssistantKit.JSON.writeValueAsString(question) + "},"
                + "{\"role\":\"assistant\",\"content\":\"reading\"},"
                + "{\"role\":\"tool\",\"content\":\"class Main {}\"}],\"tools\":[],\"tool_choice\":\"auto\"}";
    }

    private static long denials(AssistantKit kit, String reason) {
        return kit.events.stream().filter(event -> event.type().equals("AI_POLICY_DENIED")
                && reason.equals(event.payload().get("reason").asString())).count();
    }

    @Test
    void theQuestionOverTheTurnBudgetIsRejectedWithTurnBudget() {
        AssistantKit kit = kit("ASSISTED", 1);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a"));
        UUID rejectedKey = UUID.randomUUID();

        AssistantException rejected = AssistantKit.expect(() ->
                kit.service.complete(kit.principal, rejectedKey, UUID.randomUUID(), AssistantKit.body("b")));

        assertThat(rejected.status()).isEqualTo(403);
        assertThat(rejected.slug()).isEqualTo("ai-policy-denied");
        assertThat(rejected.reason()).isEqualTo("TURN_BUDGET");
        assertThat(rejected.getMessage()).contains("turn budget");
        assertThat(kit.llm.calls).isEqualTo(1);
        assertThat(kit.store.find(AssistantKit.SESSION, rejectedKey)).isEmpty();
    }

    @Test
    void aContinuationOfTheLastTurnIsNeverRejectedButCountsAsAStep() {
        AssistantKit kit = kit("AGENT", 1);
        UUID turn = UUID.randomUUID();
        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("fix it"));

        kit.service.complete(kit.principal, UUID.randomUUID(), turn, continuation("fix it"));

        AiBudget budget = kit.service.budgetAfter(kit.principal);
        assertThat(budget).isEqualTo(new AiBudget(1, 1, 2));
        AssistantException another = AssistantKit.expect(() -> kit.service.complete(kit.principal,
                UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a new question")));
        assertThat(another.reason()).isEqualTo("TURN_BUDGET");
    }

    @Test
    void theTurnBudgetAppliesToAgentBeforeTheDowngradeToAssisted() {
        AssistantKit kit = kit("AGENT", 1);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a"));

        AssistantException rejected = AssistantKit.expect(() ->
                kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("b")));

        assertThat(rejected.reason()).isEqualTo("TURN_BUDGET");
        assertThat(kit.llm.calls).isEqualTo(1);
    }

    @Test
    void aReplayOfAStepThatAlreadyRanNeitherConsumesNorIsRejectedWhenTheBudgetIsUsedUp() {
        AssistantKit kit = kit("ASSISTED", 1);
        UUID key = UUID.randomUUID();
        UUID turn = UUID.randomUUID();
        String first = kit.service.complete(kit.principal, key, turn, AssistantKit.body("a"));

        String replay = kit.service.complete(kit.principal, key, turn, AssistantKit.body("a"));

        assertThat(replay).isEqualTo(first);
        assertThat(kit.llm.calls).isEqualTo(1);
        assertThat(kit.store.budgetUsage(AssistantKit.ATTEMPT).steps()).isEqualTo(1);
    }

    @Test
    void askStepsCountAgainstTheSameBudget() {
        AssistantKit kit = kit("ASSISTED", 2);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a"));
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("b"));

        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(2, 2, 2));
        assertThat(AssistantKit.expect(() -> kit.service.complete(kit.principal, UUID.randomUUID(),
                UUID.randomUUID(), AssistantKit.body("c"))).reason()).isEqualTo("TURN_BUDGET");
    }

    @Test
    void aFailedStepDoesNotConsumeTheBudget() {
        AssistantKit kit = kit("ASSISTED", 1);
        kit.llm.failure = new IllegalStateException("model down");
        AssistantKit.expect(() -> kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(),
                AssistantKit.body("a")));
        assertThat(kit.store.budgetUsage(AssistantKit.ATTEMPT).steps()).isZero();
        kit.llm.failure = null;

        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a"));

        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(1, 1, 1));
    }

    @Test
    void aCancelledStepDoesNotConsumeTheBudget() {
        AssistantKit kit = kit("ASSISTED", 1);
        UUID key = UUID.randomUUID();
        kit.service.complete(kit.principal, key, UUID.randomUUID(), AssistantKit.body("a"));
        kit.store.finish(AssistantKit.SESSION, key, AssistantStepStore.Status.CANCELLED, null, null, null);
        // The terminal state of the first finish wins in the real store; the in-memory one overwrites, which is
        // what a step that ended CANCELLED looks like to the counters.

        assertThat(kit.store.budgetUsage(AssistantKit.ATTEMPT).steps()).isZero();
    }

    @Test
    void anAttemptWithoutBudgetBehavesAsBeforeAndReportsNoBudget() {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        for (int index = 0; index < 20; index++) {
            kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("q" + index));
        }

        assertThat(kit.service.budgetAfter(kit.principal)).isNull();
        assertThat(kit.llm.calls).isEqualTo(20);
        verify(kit.attempts, org.mockito.Mockito.never()).findByIdForUpdate(AssistantKit.ATTEMPT);
    }

    @Test
    void stepsNeverCauseARejectionAndAreReportedAsAMetric() {
        AssistantKit kit = kit("AGENT", 5);
        UUID turn = UUID.randomUUID();
        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("a"));
        for (int index = 0; index < 30; index++) {
            kit.service.complete(kit.principal, UUID.randomUUID(), turn, continuation("a"));
        }

        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(1, 5, 31));
        assertThat(kit.llm.calls).isEqualTo(31);
        assertThat(denials(kit, "TURN_BUDGET")).isZero();
    }

    @Test
    void aContinuationIsNeverRejectedEvenWhenTheTurnCapIsAlreadyUsedUp() {
        AssistantKit kit = kit("AGENT", 1);
        UUID turn = UUID.randomUUID();
        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("a"));

        for (int index = 0; index < 3; index++) {
            kit.service.complete(kit.principal, UUID.randomUUID(), turn, continuation("a"));
        }

        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(1, 1, 4));
        assertThat(denials(kit, "TURN_BUDGET")).isZero();
    }

    private static String closing(String question) {
        return "{\"model\":\"tpi-assistant\",\"stream\":false,\"messages\":[{\"role\":\"system\",\"content\":\"s\"},"
                + "{\"role\":\"user\",\"content\":" + AssistantKit.JSON.writeValueAsString(question) + "},"
                + "{\"role\":\"assistant\",\"content\":\"reading\"},"
                + "{\"role\":\"user\",\"content\":\"Summarize what you did\"}],\"tools\":[],\"tool_choice\":\"auto\"}";
    }

    @Test
    void aClosingStepWithAFinalUserMessageAndTheSameTurnIdIsNotANewTurn() {
        AssistantKit kit = kit("AGENT", 1);
        UUID turn = UUID.randomUUID();
        kit.service.complete(kit.principal, UUID.randomUUID(), turn, AssistantKit.body("fix it"));
        kit.service.complete(kit.principal, UUID.randomUUID(), turn, continuation("fix it"));

        kit.service.complete(kit.principal, UUID.randomUUID(), turn, closing("fix it"));

        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(1, 1, 3));
        assertThat(denials(kit, "TURN_BUDGET")).isZero();
    }

    @Test
    void aStepWithANewTurnIdWhenTheTurnsAreUsedUpIsRejected() {
        AssistantKit kit = kit("AGENT", 1);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a"));

        AssistantException rejected = AssistantKit.expect(() -> kit.service.complete(kit.principal,
                UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("b")));

        assertThat(rejected.reason()).isEqualTo("TURN_BUDGET");
        assertThat(denials(kit, "TURN_BUDGET")).isEqualTo(1);
    }

    @Test
    void aRequestEndingInAToolMessageWithANewTurnIdStartsATurnSoTheCapCannotBeDodged() {
        AssistantKit kit = kit("AGENT", 1);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a"));

        AssistantException rejected = AssistantKit.expect(() -> kit.service.complete(kit.principal,
                UUID.randomUUID(), UUID.randomUUID(), continuation("b")));

        assertThat(rejected.reason()).isEqualTo("TURN_BUDGET");
        assertThat(kit.service.budgetAfter(kit.principal).turnsUsed()).isEqualTo(1);
    }

    @Test
    void aMissingTurnIdIsRejectedForTheBudgetedPoliciesSoTheRoleFallbackIsNeverReached() {
        AssistantKit kit = kit("ASSISTED", 1);

        AssistantException rejected = AssistantKit.expect(() -> kit.service.complete(kit.principal,
                UUID.randomUUID(), null, AssistantKit.body("a")));

        assertThat(rejected.status()).isEqualTo(400);
        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(0, 1, 0));
    }

    @Test
    void aStepThatFailsBeforeTheModelFreesItsTurn() {
        AssistantKit kit = kit("ASSISTED", 1);
        when(kit.references.resolve(any())).thenThrow(new IllegalStateException("reference down"));

        AssistantException failed = AssistantKit.expect(() -> kit.service.complete(kit.principal,
                UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a")));

        assertThat(failed.status()).isEqualTo(502);
        assertThat(kit.service.budgetAfter(kit.principal)).isEqualTo(new AiBudget(0, 1, 0));
        assertThat(kit.llm.calls).isZero();
    }

    @Test
    void theDenialEvidenceIsWrittenOncePerAttempt() {
        AssistantKit kit = kit("ASSISTED", 1);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("a"));

        for (int index = 0; index < 3; index++) {
            AssistantKit.expect(() -> kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(),
                    AssistantKit.body("again")));
        }

        assertThat(denials(kit, "TURN_BUDGET")).isEqualTo(1);
    }

    @Test
    void streamedStepsCarryTheBudgetIncludingTheStepJustReserved() {
        String body = AssistantKit.body("hi").replace("\"stream\":false", "\"stream\":true");
        AssistantKit streaming = new AssistantKit("ASSISTED", true, AssistantKit.properties(false, true, 524288));
        streaming.useAttempt(3);

        var prepared = streaming.service.prepare(streaming.principal, UUID.randomUUID(), UUID.randomUUID(), body,
                true);

        assertThat(prepared.budget()).isEqualTo(new AiBudget(1, 3, 1));
    }

    @Test
    void twoConcurrentTurnsWithOneSlotLeftLetOnlyOneIn() throws Exception {
        AssistantKit kit = kit("ASSISTED", 1);
        SerializingTransactions transactions = new SerializingTransactions();
        kit.service.setTransactionManager(transactions);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int index = 0; index < threads; index++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(),
                            AssistantKit.body("race"));
                    return true;
                } catch (AssistantException rejected) {
                    return "TURN_BUDGET".equals(rejected.reason()) ? false : null;
                }
            }));
        }
        start.countDown();
        int admitted = 0;
        int rejected = 0;
        for (Future<Boolean> result : results) {
            Boolean outcome = result.get(10, TimeUnit.SECONDS);
            assertThat(outcome).isNotNull();
            if (outcome) {
                admitted++;
            } else {
                rejected++;
            }
        }
        pool.shutdownNow();

        assertThat(admitted).isEqualTo(1);
        assertThat(rejected).isEqualTo(threads - 1);
        assertThat(kit.llm.calls).isEqualTo(1);
        assertThat(kit.store.budgetUsage(AssistantKit.ATTEMPT).steps()).isEqualTo(1);
    }

    /** A transaction manager whose transactions exclude each other, as the row lock of the attempt does. */
    private static final class SerializingTransactions extends AbstractPlatformTransactionManager {
        private static final long serialVersionUID = 1L;
        private final transient ReentrantLock lock = new ReentrantLock();

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            lock.lock();
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            lock.unlock();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            lock.unlock();
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return false;
        }

        @Override
        protected void doSetRollbackOnly(DefaultTransactionStatus status) {
            // A rollback-only mark needs no state here: the rollback releases the lock.
        }

        @Override
        protected void doCleanupAfterCompletion(Object transaction) {
            // Nothing is bound to the thread.
        }
    }
}
