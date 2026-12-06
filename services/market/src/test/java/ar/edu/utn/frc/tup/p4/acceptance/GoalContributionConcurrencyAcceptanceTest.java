package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-9473 T06, CA3: contributions racing over real HTTP for the same goal
 * are serialized by the goal's pessimistic lock, so the committed amount
 * never exceeds the target, the surplus is trimmed or answered
 * {@code 409 goal-already-funded} ({@code goal-not-open} once the reached
 * goal is settling, US-9474 T01), a student never has two contributions in
 * flight, and a retried request is accepted once. Runs on H2 here and on
 * PostgreSQL in {@link GoalContributionConcurrencyPostgresTest}.
 */
@DisplayName("US-9473 T06: aportes concurrentes a una meta, de punta a punta")
class GoalContributionConcurrencyAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_T06_RACE";

    private static final int STUDENT_RACERS = 8;

    private static final int RETRY_RACERS = 6;

    @RepeatedTest(5)
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("CA3: 8 alumnos piden 150 con 200 faltantes: se acepta exactamente lo que falta y nunca se supera el monto")
    void studentsRacingForASmallMissingAmountNeverExceedTheTarget() throws Exception {
        Long goalId = freeGoal(COURSE_ID, 1200, 1000, null);
        List<String> students = IntStream.range(0, STUDENT_RACERS).mapToObj(i -> newStudent()).toList();

        List<ResponseEntity<String>> responses = race(STUDENT_RACERS,
                i -> contribute(COURSE_ID, goalId, students.get(i), 150, UUID.randomUUID().toString()));

        List<ResponseEntity<String>> accepted = responses.stream()
                .filter(response -> response.getStatusCode() == HttpStatus.ACCEPTED).toList();
        assertThat(responses).allSatisfy(response -> assertThat(response.getStatusCode().value())
                .as(response.getBody()).isIn(202, 409));
        // A racer served after the last hold confirmed finds the goal SETTLING (US-9474 T01).
        responses.stream().filter(response -> response.getStatusCode() == HttpStatus.CONFLICT)
                .forEach(response -> assertThat(json(response).path("type").asString()).satisfiesAnyOf(
                                type -> assertThat(type).endsWith("/goal-already-funded"),
                                type -> assertThat(type).endsWith("/goal-not-open")));
        assertThat(accepted).isNotEmpty().allSatisfy(response -> assertThat(amount(response, "effective_amount"))
                .isPositive().isLessThanOrEqualTo(BigDecimal.valueOf(150)));
        assertThat(accepted.stream().map(response -> amount(response, "effective_amount"))
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("200");
        assertThat(committedOf(goalId)).isEqualByComparingTo("1200");
        assertThat(contributionsOf(goalId)).hasSize(accepted.size());
        assertThat(holdCommandsOf(goalId)).hasSize(accepted.size());

        awaitGoal(goalId, 1200, 1200, SEEDED_CONTRIBUTORS + accepted.size());
        assertThat(contributionsOf(goalId)).allSatisfy(row ->
                assertThat(row.getStatus()).isEqualTo(GoalContributionStatus.HELD));
        assertThat(goalRepository.findById(goalId).orElseThrow().getStatus()).isEqualTo(GoalStatus.SETTLING);
    }

    @RepeatedTest(3)
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("BDD 2 / D15: el mismo alumno con keys distintas a la vez: un 202 y el resto 409 contribution-in-progress")
    void sameStudentRacingWithDifferentKeysGetsOneContributionInFlight() throws Exception {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID;

        List<ResponseEntity<String>> responses = race(RETRY_RACERS,
                i -> contribute(COURSE_ID, goalId, student, 100, UUID.randomUUID().toString()));

        assertThat(responses.stream().filter(response -> response.getStatusCode() == HttpStatus.ACCEPTED))
                .singleElement().satisfies(response -> assertThat(amount(response, "effective_amount"))
                        .isEqualByComparingTo("100"));
        responses.stream().filter(response -> response.getStatusCode() != HttpStatus.ACCEPTED)
                .forEach(response -> assertError(response, 409, "contribution-in-progress"));
        assertThat(contributionsOf(goalId)).singleElement().satisfies(row ->
                assertThat(row.getStatus()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED));
        assertThat(holdCommandsOf(goalId)).hasSize(1);
        assertThat(committedOf(goalId)).isEqualByComparingTo("100");
    }

    @RepeatedTest(3)
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("CA4: la misma key y el mismo cuerpo a la vez: todos 202 con el mismo aporte, un registro y un comando")
    void sameRequestRetriedAtTheSameTimeIsAcceptedOnce() throws Exception {
        Long goalId = freeGoal(COURSE_ID, 1200, 0, null);
        String student = MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID;
        String key = UUID.randomUUID().toString();

        List<ResponseEntity<String>> responses = race(RETRY_RACERS,
                i -> contribute(COURSE_ID, goalId, student, 100, key));

        assertThat(responses).allSatisfy(response -> assertThat(response.getStatusCode().value())
                .as(response.getBody()).isEqualTo(202));
        GoalContributionEntity row = contributionsOf(goalId).stream().reduce((a, b) -> {
            throw new AssertionError("more than one contribution row");
        }).orElseThrow();
        assertThat(responses).allSatisfy(response -> {
            assertThat(json(response).path("contribution_id").asLong()).isEqualTo(row.getId());
            assertThat(amount(response, "requested_amount")).isEqualByComparingTo("100");
            assertThat(amount(response, "effective_amount")).isEqualByComparingTo("100");
        });
        assertThat(requestsOf(goalId)).hasSize(1);
        assertThat(holdCommandsOf(goalId)).hasSize(1);
        assertThat(committedOf(goalId)).isEqualByComparingTo("100");
    }
}
