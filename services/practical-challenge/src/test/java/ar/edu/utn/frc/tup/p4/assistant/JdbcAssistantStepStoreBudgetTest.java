package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore.Status;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore.Step;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.JdbcAssistantStepStore;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The budget counters over the real columns of V188, V191 and the assistant_steps part of V214. */
class JdbcAssistantStepStoreBudgetTest {

    private EmbeddedDatabase database;
    private JdbcAssistantStepStore store;
    private JdbcTemplate jdbc;
    private final UUID session = UUID.randomUUID();
    private final UUID organization = UUID.randomUUID();

    @BeforeEach
    void setUp() throws IOException {
        database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .setName("assistant-budget-" + UUID.randomUUID())
                .addScript("classpath:db/migration/V188__assistant_steps_and_turns.sql")
                .addScript("classpath:db/migration/V191__assistant_turn_token_breakdown.sql").build();
        jdbc = new JdbcTemplate(database);
        String migration = new String(new ClassPathResource("db/migration/V214__assistant_usage_budget.sql")
                .getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines()
                .filter(line -> !line.startsWith("--")).collect(Collectors.joining("\n"));
        for (String statement : migration.split(";")) {
            if (statement.contains("assistant_steps")) {
                jdbc.execute(statement);
            }
        }
        store = new JdbcAssistantStepStore(jdbc, Clock.fixed(AssistantKit.NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() {
        database.shutdown();
    }

    private UUID reserve(String attempt, boolean startsTurn) {
        UUID key = UUID.randomUUID();
        Step step = new Step(session, key, "hash", Status.PENDING, null, null, null, organization, null);
        assertThat(store.reserve(step, attempt, startsTurn)).isTrue();
        return key;
    }

    @Test
    void countsPendingDoneAndErasedStepsAndTheOnesThatStartATurn() {
        UUID pending = reserve("attempt-1", true);
        UUID done = reserve("attempt-1", false);
        UUID erased = reserve("attempt-1", true);
        store.finish(session, done, Status.DONE, "s", null, "{}");
        store.finish(session, erased, Status.DONE, "s", null, "{}");
        jdbc.update("UPDATE assistant_steps SET status = 'ERASED' WHERE idempotency_key = ?", erased);

        AssistantStepStore.BudgetUsage usage = store.budgetUsage("attempt-1");

        assertThat(pending).isNotNull();
        assertThat(usage).isEqualTo(new AssistantStepStore.BudgetUsage(3, 2, 0));
    }

    @Test
    void failedAndCancelledStepsConsumeNothing() {
        UUID failed = reserve("attempt-1", true);
        UUID cancelled = reserve("attempt-1", true);
        reserve("attempt-1", true);
        store.finish(session, failed, Status.FAILED, null, null, null);
        store.finish(session, cancelled, Status.CANCELLED, null, null, null);

        assertThat(store.budgetUsage("attempt-1")).isEqualTo(new AssistantStepStore.BudgetUsage(1, 1, 0));
    }

    @Test
    void countsPerAttemptAndReportsRowsWrittenBeforeTheTurnMark() {
        reserve("attempt-1", true);
        reserve("attempt-2", true);
        reserve("attempt-2", false);
        Step legacy = new Step(session, UUID.randomUUID(), "hash", Status.PENDING, null, null, null, organization,
                null);
        assertThat(store.reserve(legacy, "attempt-2")).isTrue();

        assertThat(store.budgetUsage("attempt-1")).isEqualTo(new AssistantStepStore.BudgetUsage(1, 1, 0));
        assertThat(store.budgetUsage("attempt-2")).isEqualTo(new AssistantStepStore.BudgetUsage(3, 1, 1));
        assertThat(store.budgetUsage("attempt-3")).isEqualTo(new AssistantStepStore.BudgetUsage(0, 0, 0));
    }

    @Test
    void aDuplicateKeyIsNotReservedTwice() {
        UUID key = reserve("attempt-1", true);
        Step again = new Step(session, key, "hash", Status.PENDING, null, null, null, organization, null);

        assertThat(store.reserve(again, "attempt-1", true)).isFalse();
        assertThat(store.budgetUsage("attempt-1").steps()).isEqualTo(1);
    }

    @Test
    void aTurnIsIdentifiedByItsTurnIdInsideTheAttemptAndOnlyCountedStepsMatch() {
        UUID turn = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        Step step = new Step(session, key, "hash", Status.PENDING, null, null, null, organization, turn);
        assertThat(store.reserve(step, "attempt-1", true)).isTrue();

        assertThat(store.hasCountedStepOfTurn("attempt-1", turn)).isTrue();
        assertThat(store.hasCountedStepOfTurn("attempt-2", turn)).isFalse();
        assertThat(store.hasCountedStepOfTurn("attempt-1", UUID.randomUUID())).isFalse();
        store.finish(session, key, Status.FAILED, null, null, null);
        assertThat(store.hasCountedStepOfTurn("attempt-1", turn)).isFalse();
    }
}
