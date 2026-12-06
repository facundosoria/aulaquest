package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore.Status;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore.Step;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.JdbcAssistantStepStore;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcAssistantStepStoreTest {

    private EmbeddedDatabase database;
    private JdbcAssistantStepStore store;
    private final UUID session = UUID.randomUUID();
    private final UUID organization = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .setName("assistant-" + UUID.randomUUID())
                .addScript("classpath:db/migration/V188__assistant_steps_and_turns.sql")
                .addScript("classpath:db/migration/V191__assistant_turn_token_breakdown.sql").build();
        store = new JdbcAssistantStepStore(new JdbcTemplate(database),
                Clock.fixed(AssistantKit.NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() {
        database.shutdown();
    }

    private Step step(UUID key, UUID turn) {
        return new Step(session, key, "hash", Status.PENDING, null, null, null, organization, turn);
    }

    @Test
    void aFailureAfterASuccessAndASuccessAfterAFailureKeepTheFirstTerminalState() {
        UUID failedFirst = UUID.randomUUID();
        UUID doneFirst = UUID.randomUUID();
        assertThat(store.reserve(step(failedFirst, null), "attempt-1")).isTrue();
        assertThat(store.reserve(step(doneFirst, null), "attempt-2")).isTrue();
        String failure = "{\"reason\":\"STUDENT_KEY_FAILED\",\"next_turn_source\":\"SYSTEM\"}";

        store.finish(session, failedFirst, Status.FAILED, null, null, failure);
        store.finish(session, failedFirst, Status.DONE, "step", null, "{\"id\":\"x\"}");
        store.finish(session, doneFirst, Status.DONE, "step", null, "{\"id\":\"x\"}");
        store.finish(session, doneFirst, Status.FAILED, null, null, failure);

        assertThat(store.find(session, failedFirst).orElseThrow().status()).isEqualTo(Status.FAILED);
        assertThat(store.find(session, failedFirst).orElseThrow().response()).isEqualTo(failure);
        assertThat(store.find(session, doneFirst).orElseThrow().status()).isEqualTo(Status.DONE);
        assertThat(store.find(session, doneFirst).orElseThrow().response()).isEqualTo("{\"id\":\"x\"}");
    }

    @Test
    void reservesOnceAndFindsByKeyAndByEveryStepId() {
        UUID key = UUID.randomUUID();

        assertThat(store.reserve(step(key, null), "attempt-1")).isTrue();
        assertThat(store.reserve(step(key, null), "attempt-1")).isFalse();
        store.attachLlmStep(session, key, "step_remote");
        store.finish(session, key, Status.DONE, "step_local", null, "{\"id\":\"x\"}");

        Step stored = store.find(session, key).orElseThrow();
        assertThat(stored.status()).isEqualTo(Status.DONE);
        assertThat(stored.llmStepId()).isEqualTo("step_remote");
        assertThat(stored.response()).isEqualTo("{\"id\":\"x\"}");
        assertThat(store.findByStepId(session, "step_local")).isPresent();
        assertThat(store.findByStepId(session, "step_remote")).isPresent();
        assertThat(store.findByStepId(session, key.toString())).isPresent();
        assertThat(store.findByStepId(session, "other")).isEmpty();
        assertThat(store.find(UUID.randomUUID(), key)).isEmpty();
    }

    @Test
    void accumulatesATurnAndEndsItOnce() {
        UUID turn = UUID.randomUUID();
        assertThat(store.turn(session, turn)).isEmpty();

        store.addToTurn(session, turn, "attempt-1", organization, new AssistantStepStore.StepUsage(70, 30, 10, 1),
                AssistantKit.NOW, AssistantKit.NOW);
        store.addToTurn(session, turn, "attempt-1", organization, new AssistantStepStore.StepUsage(40, 10, 0, 2),
                AssistantKit.NOW.plusSeconds(5), AssistantKit.NOW.plusSeconds(5));

        var state = store.turn(session, turn).orElseThrow();
        assertThat(state.steps()).isEqualTo(2);
        assertThat(state.tokens()).isEqualTo(150);
        assertThat(state.promptTokens()).isEqualTo(110);
        assertThat(state.completionTokens()).isEqualTo(40);
        assertThat(state.cachedTokens()).isEqualTo(10);
        assertThat(state.toolCalls()).isEqualTo(3);
        assertThat(state.startedAt()).isEqualTo(AssistantKit.NOW);
        assertThat(state.finishedReason()).isNull();
        assertThat(store.finishTurn(session, turn, "cap")).isTrue();
        assertThat(store.finishTurn(session, turn, "end")).isFalse();
        assertThat(store.turn(session, turn).orElseThrow().finishedReason()).isEqualTo("cap");
        assertThat(store.finishTurn(session, UUID.randomUUID(), "end")).isFalse();
    }

    @Test
    void aNewTurnStartsWhenItsFirstStepStarted() {
        UUID turn = UUID.randomUUID();

        store.addToTurn(session, turn, "attempt-1", organization, new AssistantStepStore.StepUsage(10, 5, 0, 0),
                AssistantKit.NOW, AssistantKit.NOW.plusSeconds(20));
        store.addToTurn(session, turn, "attempt-1", organization, new AssistantStepStore.StepUsage(10, 5, 0, 0),
                AssistantKit.NOW.plusSeconds(20), AssistantKit.NOW.plusSeconds(30));

        assertThat(store.turn(session, turn).orElseThrow().startedAt()).isEqualTo(AssistantKit.NOW);
    }
}
