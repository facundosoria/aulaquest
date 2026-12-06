package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.ResponseEntity;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-9473 T06: the contribution rules over real HTTP, against the real
 * service and the mock bank. A repeated idempotency key replays the stored
 * result or answers {@code 409} (CA4) without a new command, a second
 * contribution while one is in flight answers {@code 409} (BDD 2), and every
 * row of the example table of section 3.2 gives its effective amount (CA1,
 * BDD 1).
 */
@DisplayName("US-9473 T06: reglas del aporte por HTTP, de punta a punta")
class GoalContributionRulesAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_T06_RULES";

    private static final String IN_FLIGHT_STUDENT = MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID;

    @Test
    @DisplayName("CA4: la misma key con el mismo cuerpo devuelve la misma respuesta y no manda otro comando")
    void sameKeyAndBodyReplaysTheSameAnswer() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String key = UUID.randomUUID().toString();

        ResponseEntity<String> first = contribute(COURSE_ID, goalId, IN_FLIGHT_STUDENT, 200, key);
        ResponseEntity<String> replay = contribute(COURSE_ID, goalId, IN_FLIGHT_STUDENT, 200, key);

        assertThat(first.getStatusCode().value()).as(first.getBody()).isEqualTo(202);
        assertThat(replay.getStatusCode().value()).as(replay.getBody()).isEqualTo(202);
        assertThat(json(replay)).isEqualTo(json(first));
        assertThat(holdCommandsOf(goalId)).hasSize(1);
        assertThat(requestsOf(goalId)).hasSize(1);
        assertThat(committedOf(goalId)).isEqualByComparingTo("200");
    }

    @Test
    @DisplayName("CA4: la misma key con otro monto responde 409 idempotency-key-conflict y no cambia nada")
    void sameKeyWithAnotherAmountIsAConflict() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String key = UUID.randomUUID().toString();
        contribute(COURSE_ID, goalId, IN_FLIGHT_STUDENT, 200, key);

        ResponseEntity<String> conflict = contribute(COURSE_ID, goalId, IN_FLIGHT_STUDENT, 300, key);

        assertError(conflict, 409, "idempotency-key-conflict");
        assertThat(holdCommandsOf(goalId)).hasSize(1);
        assertThat(requestsOf(goalId)).hasSize(1);
        assertThat(committedOf(goalId)).isEqualByComparingTo("200");
    }

    @Test
    @DisplayName("BDD 2: con un aporte en vuelo, otro aporte del alumno responde 409 contribution-in-progress")
    void secondContributionWhileInFlightIsRejected() {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        Long contributionId = json(contribute(COURSE_ID, goalId, IN_FLIGHT_STUDENT, 200,
                UUID.randomUUID().toString())).path("contribution_id").asLong();

        ResponseEntity<String> second = contribute(COURSE_ID, goalId, IN_FLIGHT_STUDENT, 100,
                UUID.randomUUID().toString());

        assertError(second, 409, "contribution-in-progress");
        assertThat(contribution(contributionId).getStatus()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED);
        assertThat(contribution(contributionId).getPendingAmount()).isEqualByComparingTo("200");
        assertThat(holdCommandsOf(goalId)).hasSize(1);
        assertThat(commandsOf(contributionId, "HOLD_INCREASE_REQUESTED")).isEmpty();
        assertThat(committedOf(goalId)).isEqualByComparingTo("200");
    }

    static Stream<Arguments> exampleTable() {
        return Stream.of(
                Arguments.of("FIXED 500, 1000 de 1200, pide 500 (BDD 1)", Mode.FIXED, 1000L, null, 0L, 500L, 200L),
                Arguments.of("FREE tope 1000, ya aportó 800, pide 500", Mode.FREE, 200L, 1000L, 800L, 500L, 200L),
                Arguments.of("FREE sin tope, pide 500", Mode.FREE, 1000L, null, 0L, 500L, 200L),
                Arguments.of("FREE con la meta en 1200, pide 100", Mode.FREE, 1200L, null, 0L, 100L, null),
                Arguments.of("FIXED con la meta en 1200, pide 100", Mode.FIXED, 1200L, null, 0L, 100L, null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("exampleTable")
    @DisplayName("CA1: la tabla de ejemplos de §3.2 (meta en 1000 de 1200) por HTTP")
    void exampleTableRow(String label, Mode mode, long seeded, Long cap, long before, long asks, Long effective) {
        Long goalId = mode == Mode.FIXED ? fixedGoal(COURSE_ID, 1200, seeded, 500) : freeGoal(COURSE_ID, 1200, seeded, cap);
        String student = newStudent();
        if (before > 0) {
            ResponseEntity<String> earlier = contribute(COURSE_ID, goalId, student, before, UUID.randomUUID().toString());
            awaitStatus(json(earlier).path("contribution_id").asLong(), GoalContributionStatus.HELD);
        }

        ResponseEntity<String> response = contribute(COURSE_ID, goalId, student, asks, UUID.randomUUID().toString());

        if (effective == null) {
            assertError(response, 409, "goal-already-funded");
            assertThat(contributionsOf(goalId)).isEmpty();
            return;
        }
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(202);
        assertThat(amount(response, "requested_amount")).isEqualByComparingTo(String.valueOf(asks));
        assertThat(amount(response, "effective_amount")).isEqualByComparingTo(String.valueOf(effective));
        assertThat(amount(response, "my_total_amount")).isEqualByComparingTo(String.valueOf(before + effective));
        assertThat(committedOf(goalId)).isEqualByComparingTo("1200");
        awaitStatus(json(response).path("contribution_id").asLong(), GoalContributionStatus.HELD);
    }

    /**
     * Contribution mode of a row of the example table.
     */
    enum Mode {
        FIXED,
        FREE
    }
}
