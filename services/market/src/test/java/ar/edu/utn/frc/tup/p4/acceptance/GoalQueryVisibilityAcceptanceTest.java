package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * US-9478 Task 9558: what each role sees of a collective goal, end to end.
 * Real HTTP on a random port, real security, service and H2 database; only
 * Cursos is replaced by {@link CourseCohortClientStub}, and the test builds
 * its roster or makes it fail. The six points of the task are covered with
 * seeded contribution rows: the student view carries no data of other
 * students (D16), DRAFT goals are professor only, in flight holds do not
 * count, FIXED goals hide amounts, a Cursos outage still lists the
 * contributors, and a professor of another course or a student who is not
 * enrolled gets 403.
 */
@DisplayName("US-9478 Task 9558: visibilidad D16 y consultas de metas, de punta a punta")
class GoalQueryVisibilityAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String COURSE_ID = "COURSE_GOAL_9558_VISIBILITY";

    private static final String GOALS = "/api/market/courses/{courseId}/goals";

    private static final String GOAL = GOALS + "/{goalId}";

    private static final String CONTRIBUTORS = GOAL + "/contributors";

    private static final String SUMMARY = CONTRIBUTORS + "/summary";

    private static final String STUDENT = "STUDENT";

    private static final String PROFESSOR = "PROFESSOR";

    private static final String ADMIN = "ADMIN";

    private static final long TARGET = 20_000L;

    private static final long OWN_AMOUNT = 137L;

    private static final long B_AMOUNT = 2_511L;

    private static final long C_AMOUNT = 3_893L;

    private static final long D_PENDING = 4_007L;

    /**
     * Confirmed total of the seeded goal: the held and charged rows only.
     */
    private static final long CONFIRMED = OWN_AMOUNT + B_AMOUNT + C_AMOUNT;

    /**
     * Committed total of the seeded goal: the confirmed rows plus the hold
     * still in flight.
     */
    private static final long COMMITTED = CONFIRMED + D_PENDING;

    /**
     * Fields that never reach a student, at any depth.
     */
    private static final List<String> HIDDEN_FROM_STUDENTS = List.of(
            "student_id", "display_name", "professor_id", "committed_amount",
            "contributors", "non_contributors");

    private static final String NAME_OWN = "Consultante Alfa";

    private static final String NAME_B = "Aportante Beta";

    private static final String NAME_C = "Aportante Gamma";

    private static final String NAME_D = "Pendiente Delta";

    private static final String NAME_E = "Rechazado Epsilon";

    private static final String NAME_F = "Inscripto Fi";

    /**
     * Students of the seeded FREE goal: the one who asks ({@code me}), two
     * with confirmed coins, one with a hold in flight, one rejected and one
     * enrolled who never contributed.
     */
    private record Seed(Long goalId, String me, String b, String c, String d, String e, String f) {

        /**
         * Every seeded student id.
         *
         * @return the six student ids, the one who asks first
         */
        List<String> ids() {
            return List.of(me, b, c, d, e, f);
        }
    }

    // ---------------------------------------------------------------- 1

    @Test
    @DisplayName("Punto 1: la vista del alumno no trae campos, ids, nombres ni montos de otros alumnos")
    void studentViewCarriesNothingOfOthers() {
        Seed seed = seedFreeGoal();
        installRoster(seed);

        ResponseEntity<String> list = get(GOALS, seed.me(), STUDENT, COURSE_ID);
        ResponseEntity<String> detail = get(GOAL, seed.me(), STUDENT, COURSE_ID, seed.goalId());

        assertThat(list.getStatusCode().value()).as(list.getBody()).isEqualTo(200);
        assertThat(detail.getStatusCode().value()).as(detail.getBody()).isEqualTo(200);
        assertNothingOfOthers(JsonWalk.of(list), seed);
        assertNothingOfOthers(JsonWalk.of(detail), seed);
        JsonNode own = json(detail).path("my_contribution");
        assertThat(own.path("confirmed_amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(OWN_AMOUNT));
        assertThat(own.path("pending_amount").decimalValue()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(own.path("status").asString()).isEqualTo("HELD");
    }

    @Test
    @DisplayName("Punto 1, control positivo: el mismo recorrido sí encuentra esos datos en /contributors del docente")
    void walkFindsTheDataInTheProfessorListing() {
        Seed seed = seedFreeGoal();
        installRoster(seed);

        ResponseEntity<String> response = get(CONTRIBUTORS, PROFESSOR_ID, PROFESSOR, COURSE_ID, seed.goalId());

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonWalk walk = JsonWalk.of(response);
        assertThat(walk.fields).contains("student_id", "display_name", "contributors", "non_contributors",
                "confirmed_amount");
        for (String id : List.of(seed.b(), seed.c(), seed.me(), seed.d(), seed.e(), seed.f())) {
            assertThat(walk.hasText(id)).as("id " + id).isTrue();
        }
        for (String name : List.of(NAME_OWN, NAME_B, NAME_C, NAME_D, NAME_E, NAME_F)) {
            assertThat(walk.hasText(name)).as("name " + name).isTrue();
        }
        for (long amount : List.of(OWN_AMOUNT, B_AMOUNT, C_AMOUNT)) {
            assertThat(walk.hasAmount(amount)).as("amount " + amount).isTrue();
        }
    }

    // ---------------------------------------------------------------- 2

    @Test
    @DisplayName("Punto 2: el alumno no ve la meta DRAFT (listado, filtro y detalle) y el docente sí")
    void draftGoalIsForProfessorsOnly() {
        Long open = freeGoal(COURSE_ID, TARGET, 0, null);
        Long draft = draftGoal();
        String student = newStudent();

        assertThat(goalIds(get(GOALS, student, STUDENT, COURSE_ID))).contains(open).doesNotContain(draft);
        assertThat(goalIds(get(GOALS + "?status=DRAFT", student, STUDENT, COURSE_ID))).doesNotContain(draft);
        assertThat(goalIds(get(GOALS + "?status=OPEN", student, STUDENT, COURSE_ID))).contains(open);
        assertError(get(GOAL, student, STUDENT, COURSE_ID, draft), 404, "goal-not-found");

        assertThat(goalIds(get(GOALS, PROFESSOR_ID, PROFESSOR, COURSE_ID))).contains(open, draft);
        assertThat(goalIds(get(GOALS + "?status=DRAFT", PROFESSOR_ID, PROFESSOR, COURSE_ID))).contains(draft)
                .doesNotContain(open);
        ResponseEntity<String> detail = get(GOAL, PROFESSOR_ID, PROFESSOR, COURSE_ID, draft);
        assertThat(detail.getStatusCode().value()).as(detail.getBody()).isEqualTo(200);
        assertThat(json(detail).path("status").asString()).isEqualTo("DRAFT");
    }

    // ---------------------------------------------------------------- 3

    @Test
    @DisplayName("Punto 3: con aportes en vuelo el progreso del alumno usa solo lo confirmado")
    void inFlightHoldsDoNotCountForTheStudent() {
        Seed seed = seedFreeGoal();
        installRoster(seed);
        int confirmedPercent = (int) (CONFIRMED * 100 / TARGET);
        int committedPercent = (int) (COMMITTED * 100 / TARGET);
        assertThat(confirmedPercent).isNotEqualTo(committedPercent);

        ResponseEntity<String> list = get(GOALS, seed.me(), STUDENT, COURSE_ID);
        ResponseEntity<String> detail = get(GOAL, seed.me(), STUDENT, COURSE_ID, seed.goalId());

        JsonNode inList = goalNode(list, seed.goalId());
        for (JsonNode view : List.of(inList, json(detail))) {
            assertThat(view.path("confirmed_amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(CONFIRMED));
            assertThat(view.path("progress_percent").asInt()).isEqualTo(confirmedPercent);
            assertThat(view.path("contributors_count").asInt()).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("Punto 3: el aportante en vuelo ve su pendiente y la meta no lo cuenta")
    void theInFlightStudentSeesHisPendingAmountOnly() {
        Seed seed = seedFreeGoal();

        ResponseEntity<String> detail = get(GOAL, seed.d(), STUDENT, COURSE_ID, seed.goalId());

        assertThat(detail.getStatusCode().value()).as(detail.getBody()).isEqualTo(200);
        JsonNode view = json(detail);
        assertThat(view.path("confirmed_amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(CONFIRMED));
        JsonNode own = view.path("my_contribution");
        assertThat(own.path("status").asString()).isEqualTo("HOLD_REQUESTED");
        assertThat(own.path("pending_amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(D_PENDING));
        assertThat(own.path("confirmed_amount").decimalValue()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Punto 3: /contributors omite el HOLD_REQUESTED y el REJECTED, y el docente ve el comprometido")
    void contributorsLeaveOutTheInFlightAndRejectedRows() {
        Seed seed = seedFreeGoal();
        installRoster(seed);

        ResponseEntity<String> contributors = get(CONTRIBUTORS, PROFESSOR_ID, PROFESSOR, COURSE_ID, seed.goalId());
        ResponseEntity<String> detail = get(GOAL, PROFESSOR_ID, PROFESSOR, COURSE_ID, seed.goalId());

        assertThat(contributors.getStatusCode().value()).as(contributors.getBody()).isEqualTo(200);
        assertThat(texts(json(contributors).path("contributors"), "student_id"))
                .containsExactly(seed.b(), seed.c(), seed.me());
        assertThat(JsonWalk.of(contributors).hasAmount(D_PENDING)).isFalse();
        JsonNode view = json(detail);
        assertThat(view.path("committed_amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(COMMITTED));
        assertThat(view.path("confirmed_amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(CONFIRMED));
        assertThat(view.path("has_contributions").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- 4

    @Test
    @DisplayName("Punto 4: en una meta FIXED los aportantes salen sin monto")
    void fixedGoalContributorsHaveNoAmount() {
        Long goalId = fixedGoal(COURSE_ID, 1_000, 0, 100);
        String x = newStudent();
        String y = newStudent();
        String z = newStudent();
        setAmounts(goalId, 300, 300, 3);
        seedRow(goalId, x, GoalContributionStatus.HELD, 100, 0, 1);
        seedRow(goalId, y, GoalContributionStatus.HELD, 100, 0, 2);
        seedRow(goalId, z, GoalContributionStatus.CHARGED, 100, 0, 3);

        ResponseEntity<String> response = get(CONTRIBUTORS, PROFESSOR_ID, PROFESSOR, COURSE_ID, goalId);

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode body = json(response);
        assertThat(body.path("contribution_mode").asString()).isEqualTo("FIXED");
        assertThat(texts(body.path("contributors"), "student_id")).containsExactly(x, y, z);
        for (JsonNode contributor : body.path("contributors")) {
            assertThat(contributor.has("confirmed_amount")).as(contributor.toString()).isFalse();
        }
        assertThat(JsonWalk.of(response).fields).doesNotContain("confirmed_amount");
    }

    @Test
    @DisplayName("Punto 4: en una meta FREE cada aportante trae su monto confirmado")
    void freeGoalContributorsHaveTheirAmount() {
        Seed seed = seedFreeGoal();

        ResponseEntity<String> response = get(CONTRIBUTORS, PROFESSOR_ID, PROFESSOR, COURSE_ID, seed.goalId());

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode body = json(response);
        assertThat(body.path("contribution_mode").asString()).isEqualTo("FREE");
        Map<String, BigDecimal> amounts = new HashMap<>();
        for (JsonNode contributor : body.path("contributors")) {
            amounts.put(contributor.path("student_id").asString(), contributor.path("confirmed_amount").decimalValue());
        }
        assertThat(amounts).hasSize(3);
        assertThat(amounts.get(seed.me())).isEqualByComparingTo(BigDecimal.valueOf(OWN_AMOUNT));
        assertThat(amounts.get(seed.b())).isEqualByComparingTo(BigDecimal.valueOf(B_AMOUNT));
        assertThat(amounts.get(seed.c())).isEqualByComparingTo(BigDecimal.valueOf(C_AMOUNT));
    }

    // ---------------------------------------------------------------- DEC-048

    @Test
    @DisplayName("DEC-048: el alumno ve en /contributors/summary el nombre y el monto de cada aportante, sin ids")
    void studentSeesNamesAndAmountsInTheSummary() {
        Seed seed = seedFreeGoal();
        installRoster(seed);

        ResponseEntity<String> response = get(SUMMARY, seed.me(), STUDENT, COURSE_ID, seed.goalId());

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode rows = json(response).path("contributors");
        assertThat(texts(rows, "display_name")).containsExactly(NAME_B, NAME_C, NAME_OWN);
        assertThat(rows.get(0).path("amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(B_AMOUNT));
        assertThat(rows.get(1).path("amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(C_AMOUNT));
        assertThat(rows.get(2).path("amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(OWN_AMOUNT));
        assertThat(rows.get(2).path("is_me").asBoolean()).isTrue();
        assertThat(rows.get(0).path("is_me").asBoolean()).isFalse();
        assertThat(JsonWalk.of(response).fields).doesNotContain("student_id", "status", "non_contributors");
        assertThat(JsonWalk.of(response).hasAmount(D_PENDING)).isFalse();
        for (String id : seed.ids()) {
            assertThat(JsonWalk.of(response).hasText(id)).as("id " + id).isFalse();
        }
    }

    @Test
    @DisplayName("DEC-048: un alumno que no está inscripto no ve el resumen de aportantes")
    void outsiderCannotReadTheSummary() {
        Seed seed = seedFreeGoal();

        ResponseEntity<String> response = get(SUMMARY, CourseCohortClientStub.UNENROLLED_STUDENT_ID, STUDENT,
                COURSE_ID, seed.goalId());

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(403);
    }

    // ---------------------------------------------------------------- 5

    @Test
    @DisplayName("Punto 5: con Cursos caído /contributors responde 200, con los aportantes y sin no aportantes")
    void coursesDownStillListsTheContributors() {
        Seed seed = seedFreeGoal();
        doThrow(new CourseServiceUnavailableException()).when(courseCohortClient).listCohortStudents(any(), any());

        ResponseEntity<String> response = get(CONTRIBUTORS, PROFESSOR_ID, PROFESSOR, COURSE_ID, seed.goalId());

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode body = json(response);
        assertThat(body.path("non_contributors_available").asBoolean(true)).isFalse();
        assertThat(body.path("non_contributors").isArray()).isTrue();
        assertThat(body.path("non_contributors")).isEmpty();
        assertThat(texts(body.path("contributors"), "student_id")).containsExactly(seed.b(), seed.c(), seed.me());
        for (JsonNode contributor : body.path("contributors")) {
            assertThat(contributor.path("display_name").isMissingNode() || contributor.path("display_name").isNull())
                    .as(contributor.toString()).isTrue();
        }
    }

    @Test
    @DisplayName("Punto 5: con Cursos bien, los aportantes traen nombre y los no aportantes son los inscriptos sin aporte")
    void coursesUpNamesTheContributorsAndListsTheRest() {
        Seed seed = seedFreeGoal();
        installRoster(seed);

        ResponseEntity<String> response = get(CONTRIBUTORS, PROFESSOR_ID, PROFESSOR, COURSE_ID, seed.goalId());

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode body = json(response);
        assertThat(body.path("non_contributors_available").asBoolean(false)).isTrue();
        Map<String, String> names = new HashMap<>();
        for (JsonNode contributor : body.path("contributors")) {
            names.put(contributor.path("student_id").asString(), contributor.path("display_name").asString());
        }
        assertThat(names).containsEntry(seed.b(), NAME_B).containsEntry(seed.c(), NAME_C)
                .containsEntry(seed.me(), NAME_OWN).hasSize(3);
        Map<String, String> rest = new HashMap<>();
        for (JsonNode student : body.path("non_contributors")) {
            rest.put(student.path("student_id").asString(), student.path("display_name").asString());
        }
        assertThat(rest).containsEntry(seed.d(), NAME_D).containsEntry(seed.e(), NAME_E)
                .containsEntry(seed.f(), NAME_F).hasSize(3);
    }

    // ---------------------------------------------------------------- 6

    @Test
    @DisplayName("Punto 6: el profesor de otro curso recibe 403 professor-not-assigned en las tres consultas")
    void professorOfAnotherCourseIsRefused() {
        Seed seed = seedFreeGoal();
        String other = CourseCohortClientStub.OTHER_COURSE_INSTRUCTOR_ID;

        assertError(get(GOALS, other, PROFESSOR, COURSE_ID), 403, "professor-not-assigned");
        assertError(get(GOAL, other, PROFESSOR, COURSE_ID, seed.goalId()), 403, "professor-not-assigned");
        assertError(get(CONTRIBUTORS, other, PROFESSOR, COURSE_ID, seed.goalId()), 403, "professor-not-assigned");
    }

    @Test
    @DisplayName("Punto 6: el alumno no inscripto recibe 403 student-not-enrolled y access-denied en /contributors")
    void unenrolledStudentIsRefused() {
        Seed seed = seedFreeGoal();
        String outsider = CourseCohortClientStub.UNENROLLED_STUDENT_ID;

        assertError(get(GOALS, outsider, STUDENT, COURSE_ID), 403, "student-not-enrolled");
        assertError(get(GOAL, outsider, STUDENT, COURSE_ID, seed.goalId()), 403, "student-not-enrolled");
        assertError(get(CONTRIBUTORS, outsider, STUDENT, COURSE_ID, seed.goalId()), 403, "access-denied");
    }

    @Test
    @DisplayName("Punto 6: el alumno inscripto recibe 403 access-denied en /contributors")
    void enrolledStudentCannotReadTheContributors() {
        Seed seed = seedFreeGoal();

        assertError(get(CONTRIBUTORS, seed.me(), STUDENT, COURSE_ID, seed.goalId()), 403, "access-denied");
    }

    // ---------------------------------------------------------------- admin

    @Test
    @DisplayName("ADMIN: recibe la vista del docente y /contributors, sin chequeo de asignación al curso")
    void adminSkipsTheAssignmentCheck() {
        Seed seed = seedFreeGoal();
        installRoster(seed);
        String unassigned = CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID;

        assertError(get(GOAL, unassigned, PROFESSOR, COURSE_ID, seed.goalId()), 403, "professor-not-assigned");
        ResponseEntity<String> detail = get(GOAL, unassigned, ADMIN, COURSE_ID, seed.goalId());
        ResponseEntity<String> contributors = get(CONTRIBUTORS, unassigned, ADMIN, COURSE_ID, seed.goalId());

        assertThat(detail.getStatusCode().value()).as(detail.getBody()).isEqualTo(200);
        JsonNode view = json(detail);
        assertThat(view.path("committed_amount").decimalValue()).isEqualByComparingTo(BigDecimal.valueOf(COMMITTED));
        assertThat(view.has("my_contribution")).isFalse();
        assertThat(contributors.getStatusCode().value()).as(contributors.getBody()).isEqualTo(200);
        assertThat(texts(json(contributors).path("contributors"), "student_id"))
                .containsExactly(seed.b(), seed.c(), seed.me());
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Asserts that a student view holds no field, id, name or amount that
     * belongs to another student (D16). The student who asks is checked too:
     * the view never repeats an id or a name.
     *
     * @param walk every field name and value of the response
     * @param seed the seeded students
     */
    private static void assertNothingOfOthers(JsonWalk walk, Seed seed) {
        assertThat(walk.fields).doesNotContainAnyElementsOf(HIDDEN_FROM_STUDENTS);
        for (String id : seed.ids()) {
            assertThat(walk.hasText(id)).as("id " + id).isFalse();
        }
        for (String name : List.of(NAME_OWN, NAME_B, NAME_C, NAME_D, NAME_E, NAME_F)) {
            assertThat(walk.hasText(name)).as("name " + name).isFalse();
        }
        for (long amount : List.of(B_AMOUNT, C_AMOUNT, D_PENDING)) {
            assertThat(walk.hasAmount(amount)).as("amount " + amount).isFalse();
        }
    }

    /**
     * Gets a path with the identity headers of a user, never throwing on an
     * error status.
     *
     * @param path path template, with the query when it has one
     * @param userId requester, sent as {@code X-User-Id}
     * @param role role, sent as {@code X-User-Roles}
     * @param variables values of the path variables
     * @return the raw response
     */
    private ResponseEntity<String> get(String path, String userId, String role, Object... variables) {
        return client.get()
                .uri(path, variables)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    /**
     * Makes Cursos answer the roster of the course with a name for every
     * seeded student, so a name leaking into a response would show up.
     *
     * @param seed the seeded students
     */
    private void installRoster(Seed seed) {
        doReturn(new CohortStudentRoster(true, List.of(
                new CohortStudent(seed.me(), NAME_OWN),
                new CohortStudent(seed.b(), NAME_B),
                new CohortStudent(seed.c(), NAME_C),
                new CohortStudent(seed.d(), NAME_D),
                new CohortStudent(seed.e(), NAME_E),
                new CohortStudent(seed.f(), NAME_F))))
                .when(courseCohortClient).listCohortStudents(TestOrganizations.ORG_A, COURSE_ID);
    }

    /**
     * Seeds an open FREE goal with the rows of every kind: two students with
     * confirmed coins (one held, one charged), the one who asks, a hold in
     * flight and a rejected one. The goal totals are coherent with the rows:
     * the committed amount holds what is in flight, the confirmed one does not.
     *
     * @return the goal and its students
     */
    private Seed seedFreeGoal() {
        Long goalId = freeGoal(COURSE_ID, TARGET, 0, null);
        Seed seed = new Seed(goalId, newStudent(), newStudent(), newStudent(),
                MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID, newStudent(), newStudent());
        setAmounts(goalId, CONFIRMED, COMMITTED, 3);
        seedRow(goalId, seed.b(), GoalContributionStatus.HELD, B_AMOUNT, 0, 1);
        seedRow(goalId, seed.c(), GoalContributionStatus.CHARGED, C_AMOUNT, 0, 2);
        seedRow(goalId, seed.me(), GoalContributionStatus.HELD, OWN_AMOUNT, 0, 3);
        seedRow(goalId, seed.d(), GoalContributionStatus.HOLD_REQUESTED, 0, D_PENDING, 4);
        seedRow(goalId, seed.e(), GoalContributionStatus.REJECTED, 0, 0, 5);
        return seed;
    }

    /**
     * Sets the totals of a seeded goal.
     *
     * @param goalId the goal
     * @param confirmed confirmed amount
     * @param committed committed amount
     * @param contributors contributors count
     */
    private void setAmounts(Long goalId, long confirmed, long committed, int contributors) {
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        goal.updateAmounts(BigDecimal.valueOf(confirmed), BigDecimal.valueOf(committed), goal.getTargetAmount());
        goal.setContributorsCount(contributors);
        goalRepository.save(goal);
    }

    /**
     * Saves a contribution row. A hold in flight has no hold id yet.
     *
     * @param goalId the goal
     * @param studentId the contributing student
     * @param status status of the row
     * @param confirmed confirmed amount
     * @param pending pending amount
     * @param minute minutes after the start of the hour, to fix the order
     */
    private void seedRow(Long goalId, String studentId, GoalContributionStatus status, long confirmed, long pending,
            int minute) {
        goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId(status.isInFlight() || status == GoalContributionStatus.REJECTED
                        ? null : "hold-" + UUID.randomUUID())
                .confirmedAmount(BigDecimal.valueOf(confirmed))
                .pendingAmount(BigDecimal.valueOf(pending))
                .status(status)
                .itemStatus(GoalContributionEntity.initialItemStatusFor(GoalBenefitType.ITEM))
                .createdAt(LocalDateTime.now().minusHours(1).plusMinutes(minute))
                .build());
    }

    /**
     * Saves a FREE goal in DRAFT, which the shared helpers cannot build.
     *
     * @return the goal id
     */
    private Long draftGoal() {
        Long goalId = goalRepository.save(GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .goalRef(UUID.randomUUID())
                .title("Borrador de la meta")
                .benefitType(GoalBenefitType.ITEM)
                .itemType(ItemType.SHIELD)
                .itemName(SEEDED_ITEM_NAME)
                .itemConfiguration("{\"charges\":2,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}")
                .contributionMode(GoalContributionMode.FREE)
                .targetAmount(BigDecimal.valueOf(TARGET))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalStatus.DRAFT)
                .deleted(false)
                .build()).getId();
        goalIds.add(goalId);
        return goalId;
    }

    /**
     * Goal ids of a listing response.
     *
     * @param response a page of goals
     * @return the {@code goal_id} of each item
     */
    private static List<Long> goalIds(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : json(response).path("content")) {
            ids.add(item.path("goal_id").asLong());
        }
        return ids;
    }

    /**
     * The item of a listing that belongs to the given goal.
     *
     * @param response a page of goals
     * @param goalId the goal to find
     * @return its item
     */
    private static JsonNode goalNode(ResponseEntity<String> response, Long goalId) {
        for (JsonNode item : json(response).path("content")) {
            if (goalId.equals(item.path("goal_id").asLong())) {
                return item;
            }
        }
        throw new AssertionError("Goal " + goalId + " is not in " + response.getBody());
    }

    /**
     * Text values of one field in every item of an array.
     *
     * @param array the array
     * @param field the field to read
     * @return the values, in order
     */
    private static List<String> texts(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        for (JsonNode item : array) {
            values.add(item.path(field).asString());
        }
        return values;
    }

    /**
     * Every field name and every value of a JSON body, at any depth.
     */
    private static final class JsonWalk {

        private final Set<String> fields = new HashSet<>();

        private final List<JsonNode> leaves = new ArrayList<>();

        /**
         * Walks the body of a response.
         *
         * @param response the response
         * @return what the body holds
         */
        static JsonWalk of(ResponseEntity<String> response) {
            JsonWalk walk = new JsonWalk();
            walk.visit(json(response));
            return walk;
        }

        /**
         * Adds a node to the walk: an object adds its field names and visits
         * its values, an array visits its items, anything else is a value.
         *
         * @param node the node to walk
         */
        private void visit(JsonNode node) {
            if (node.isObject()) {
                for (Map.Entry<String, JsonNode> entry : node.properties()) {
                    fields.add(entry.getKey());
                    visit(entry.getValue());
                }
            } else if (node.isArray()) {
                for (JsonNode child : node) {
                    visit(child);
                }
            } else {
                leaves.add(node);
            }
        }

        /**
         * Tells whether a text value holds the fragment.
         *
         * @param fragment an id or a name
         * @return {@code true} when some text contains it
         */
        boolean hasText(String fragment) {
            return leaves.stream().anyMatch(leaf -> leaf.isString() && leaf.asString().contains(fragment));
        }

        /**
         * Tells whether a numeric value equals the amount, whatever its scale
         * ({@code 251} equals {@code 251.00}).
         *
         * @param amount the amount
         * @return {@code true} when some number equals it
         */
        boolean hasAmount(long amount) {
            return leaves.stream().anyMatch(leaf -> leaf.isNumber()
                    && leaf.decimalValue().compareTo(BigDecimal.valueOf(amount)) == 0);
        }
    }
}
