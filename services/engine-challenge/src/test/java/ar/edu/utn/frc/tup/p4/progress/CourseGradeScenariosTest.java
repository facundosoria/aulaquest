package ar.edu.utn.frc.tup.p4.progress;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import java.util.Set;
import java.util.HashSet;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.progress.ProgressConfiguration;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** PostgreSQL and HTTP scenarios of the course grade views against real attempt facts. */
@AutoConfigureMockMvc
@SpringBootTest(classes = {ProgressWebFixture.class, CourseGradeScenariosTest.Slice.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CourseGradeScenariosTest {
    private static final UUID AUTHOR = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER_COURSE = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID FIRST_STUDENT = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID SECOND_STUDENT = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
    private static final UUID THIRD_STUDENT = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000003");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 10, 1, 9, 0);
    private static final LocalDateTime FIRST_ACTIVITY = LocalDateTime.of(2026, 10, 2, 10, 0);
    private static final LocalDateTime LAST_ACTIVITY = LocalDateTime.of(2026, 10, 8, 18, 30);
    private static final String STUDENTS = "/api/engine-challenge/courses/" + COURSE + "/students/";
    private static final String GRADES = "/api/engine-challenge/courses/" + COURSE + "/grades";
    private static final String SCOPE = "?challenge_ids=%s&mandatory_challenge_ids=%s&student_ids=%s";
    private static final String QUEUE = "/api/engine-challenge/courses/" + COURSE + "/attempts";
    private static final String VALIDATION_FAILED = "https://tpi.utn.frc/errors/validation-failed";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(CourseGradeScenariosTest.class);

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc http;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @MockitoBean CourseAccessClient courseAccess;
    @MockitoBean CourseParametersProvider parameters;

    private UUID mandatoryChallenge;
    private UUID mandatoryVersion;
    private UUID optionalChallenge;
    private UUID optionalVersion;
    private UUID untouchedChallenge;
    private UUID untouchedVersion;

    /** Isolated slice: persistence and HTTP without scheduling or message consumers. */
    @TestConfiguration(proxyBeanMethods = false)
    @Import({ProgressWebFixture.class, ProgressConfiguration.class})
    static class Slice {
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void seedCourse() {
        jdbc.execute("TRUNCATE attempt_result, attempt, challenge_progress, challenge_version, challenge CASCADE");
        // Enrollment is enforced by default; these students belong to their course.
        when(courseAccess.belongsToStudent(any(), any(), any())).thenReturn(true);
        SeededChallenge mandatory = seedChallenge("TP 1 - Obligatorio", ChallengeType.THEORETICAL, 1, CountedAttempt.BEST);
        mandatoryChallenge = mandatory.challengeId();
        mandatoryVersion = mandatory.versionId();
        SeededChallenge optional = seedChallenge("TP 2 - Optativo", ChallengeType.PRACTICAL, 0, CountedAttempt.LAST);
        optionalChallenge = optional.challengeId();
        optionalVersion = optional.versionId();
        SeededChallenge untouched = seedChallenge("TP 3 - Sin intentos", ChallengeType.THEORETICAL, 0, CountedAttempt.BEST);
        untouchedChallenge = untouched.challengeId();
        untouchedVersion = untouched.versionId();
        when(courseAccess.belongsToProfessor(AUTHOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        // The prospective ceiling does not bind here: min(version retries, 10) keeps the version value.
        when(parameters.forCourse(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return ProgressParametersFixtures.cohort(10);
        });
        when(parameters.forCourse(OTHER_COURSE, TestOrganizations.TEST_ORGANIZATION)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return ProgressParametersFixtures.cohort(10);
        });
    }

    @Test
    @DisplayName("The commission keeps the counted score and the pending corrections")
    void commissionKeepsCountedScoreAndCounters() throws Exception {
        UUID countedAttempt = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(countedAttempt, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        UUID retry = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 2, true, LAST_ACTIVITY);
        seedResult(retry, "60.00", AcademicResultStatus.FAILED, LAST_ACTIVITY.plusMinutes(5));
        UUID optional = seedAttempt(FIRST_STUDENT, optionalChallenge, optionalVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, LAST_ACTIVITY);
        seedResult(optional, "40.00", AcademicResultStatus.FAILED, LAST_ACTIVITY.plusMinutes(5));
        UUID recovery = seedAttempt(FIRST_STUDENT, optionalChallenge, optionalVersion,
                ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED, null, false, LAST_ACTIVITY);
        seedResult(recovery, "90.00", AcademicResultStatus.PASSED, LAST_ACTIVITY.plusMinutes(5));
        seedAttempt(SECOND_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED, 1, false, LAST_ACTIVITY);

        http.perform(professorRequest(GRADES + scope())).andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE.toString()))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.content[0].student_id").value(FIRST_STUDENT.toString()))
                // BEST keeps the first attempt: 70.00 beats the 60.00 of the retry.
                .andExpect(jsonPath("$.content[0].final_score").value(70.0))
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[0].challenges_total").value(3))
                .andExpect(jsonPath("$.content[0].challenges_passed").value(1))
                .andExpect(jsonPath("$.content[0].mandatory_total").value(2))
                .andExpect(jsonPath("$.content[0].mandatory_passed").value(1))
                .andExpect(jsonPath("$.content[0].pending_correction").value(0))
                .andExpect(jsonPath("$.content[0].last_activity_at").value("2026-10-08T18:30:00"))
                .andExpect(jsonPath("$.content[1].student_id").value(SECOND_STUDENT.toString()))
                .andExpect(jsonPath("$.content[1].final_score").value(nullValue()))
                .andExpect(jsonPath("$.content[1].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[1].pending_correction").value(1))
                .andExpect(jsonPath("$.content[2].student_id").value(THIRD_STUDENT.toString()))
                .andExpect(jsonPath("$.content[2].status").value("NOT_STARTED"))
                .andExpect(jsonPath("$.content[2].challenges_total").value(3))
                .andExpect(jsonPath("$.content[2].mandatory_total").value(2));
    }

    @Test
    @DisplayName("Without a roster the commission answers only the students that hold attempts")
    void commissionWithoutRosterAnswersStudentsWithAttempts() throws Exception {
        UUID attempt = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(attempt, "75.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));

        http.perform(professorRequest(GRADES)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].student_id").value(FIRST_STUDENT.toString()))
                .andExpect(jsonPath("$.content[0].challenges_total").value(1))
                .andExpect(jsonPath("$.content[0].final_score").value(75.0))
                .andExpect(jsonPath("$.content[0].status").value("APPROVED"));
    }

    @Test
    @DisplayName("AVERAGE_ALL averages the optional challenge and still reports the course open")
    void averageAllAveragesTheOptionalChallenge() throws Exception {
        UUID attempt = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(attempt, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        UUID optional = seedAttempt(FIRST_STUDENT, optionalChallenge, optionalVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, LAST_ACTIVITY);
        seedResult(optional, "40.00", AcademicResultStatus.FAILED, LAST_ACTIVITY.plusMinutes(5));

        http.perform(professorRequest(GRADES + scope() + "&rule=AVERAGE_ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].final_score").value(55.0))
                .andExpect(jsonPath("$.content[0].rule").value("AVERAGE_ALL"))
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"));
    }

    @Test
    @DisplayName("The matrix paints every cell of the commission in one call")
    void matrixPaintsEveryCell() throws Exception {
        UUID counted = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(counted, "88.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        UUID pending = seedAttempt(SECOND_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.PENDING_MANUAL, 1, false, LAST_ACTIVITY);
        seedResult(pending, "95.00", AcademicResultStatus.PASSED, LAST_ACTIVITY.plusMinutes(5));

        http.perform(professorRequest(GRADES + "/matrix" + scope())).andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges.length()").value(3))
                .andExpect(jsonPath("$.challenges[0].challenge_id").value(mandatoryChallenge.toString()))
                .andExpect(jsonPath("$.challenges[0].mandatory").value(true))
                .andExpect(jsonPath("$.challenges[0].content_type").value("THEORETICAL"))
                .andExpect(jsonPath("$.challenges[1].challenge_id").value(optionalChallenge.toString()))
                .andExpect(jsonPath("$.challenges[1].mandatory").value(false))
                .andExpect(jsonPath("$.rows.length()").value(3))
                .andExpect(jsonPath("$.rows[0].student_id").value(FIRST_STUDENT.toString()))
                .andExpect(jsonPath("$.rows[0].cells[0].counted_score").value(88.0))
                .andExpect(jsonPath("$.rows[0].cells[0].counted_attempt_id").value(counted.toString()))
                .andExpect(jsonPath("$.rows[0].cells[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.rows[0].cells[0].attempts_used").value(1))
                .andExpect(jsonPath("$.rows[1].cells[0].counted_score").value(nullValue()))
                .andExpect(jsonPath("$.rows[1].cells[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.rows[1].cells[0].pending_correction").value(true))
                .andExpect(jsonPath("$.rows[2].cells[0].status").value("NOT_STARTED"));
    }

    @Test
    @DisplayName("The breakdown exposes the counted attempt and hides the preliminary score from the student")
    void breakdownExposesTheCountedAttempt() throws Exception {
        UUID counted = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(counted, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        UUID retry = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 2, true, LAST_ACTIVITY);
        seedResult(retry, "60.00", AcademicResultStatus.FAILED, LAST_ACTIVITY.plusMinutes(5));
        UUID recovery = seedAttempt(FIRST_STUDENT, optionalChallenge, optionalVersion,
                ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED, null, false, LAST_ACTIVITY);
        seedResult(recovery, "90.00", AcademicResultStatus.PASSED, LAST_ACTIVITY.plusMinutes(5));
        UUID preliminary = seedAttempt(FIRST_STUDENT, untouchedChallenge, untouchedVersion,
                ChallengeCategory.NORMAL, AttemptStatus.PENDING_MANUAL, 1, false, LAST_ACTIVITY);
        seedResult(preliminary, "95.00", AcademicResultStatus.PASSED, LAST_ACTIVITY.plusMinutes(5));

        String route = STUDENTS + FIRST_STUDENT + "/grade/breakdown" + scope();
        http.perform(professorRequest(route)).andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(FIRST_STUDENT.toString()))
                .andExpect(jsonPath("$.challenges.length()").value(3))
                .andExpect(jsonPath("$.challenges[0].counted_attempt_id").value(counted.toString()))
                .andExpect(jsonPath("$.challenges[0].best_score").value(70.0))
                .andExpect(jsonPath("$.challenges[0].counted_score").value(70.0))
                .andExpect(jsonPath("$.challenges[0].verdict").value("PASSED"))
                .andExpect(jsonPath("$.challenges[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.challenges[0].attempts_used").value(2))
                .andExpect(jsonPath("$.challenges[0].attempts_left").value(0))
                .andExpect(jsonPath("$.challenges[0].late").value(false))
                .andExpect(jsonPath("$.challenges[0].attempts.length()").value(2))
                .andExpect(jsonPath("$.challenges[0].attempts[1].late").value(true))
                .andExpect(jsonPath("$.challenges[0].attempts[1].category").value("NORMAL"))
                .andExpect(jsonPath("$.challenges[0].attempts[1].evaluated_at").exists())
                // A RECOVERY attempt is audited but never defines the counted score of the challenge.
                .andExpect(jsonPath("$.challenges[1].attempts[0].category").value("RECOVERY"))
                .andExpect(jsonPath("$.challenges[1].counted_score").value(nullValue()))
                .andExpect(jsonPath("$.challenges[2].pending_correction").value(true))
                .andExpect(jsonPath("$.challenges[2].attempts[0].score").value(95.0));

        http.perform(studentRequest(STUDENTS + "me/grade/breakdown" + scope(), FIRST_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[2].attempts[0].score").value(nullValue()))
                .andExpect(jsonPath("$.challenges[2].attempts[0].verdict").value(nullValue()));
    }

    @Test
    @DisplayName("The pending queue lists the attempts awaiting correction and honours an explicit filter")
    void pendingQueueListsAttemptsAwaitingCorrection() throws Exception {
        UUID counted = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(counted, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        seedAttempt(SECOND_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED, 1, false, LAST_ACTIVITY);
        seedAttempt(SECOND_STUDENT, optionalChallenge, optionalVersion,
                ChallengeCategory.NORMAL, AttemptStatus.PENDING_MANUAL, 1, false, LAST_ACTIVITY);

        String route = "/api/engine-challenge/courses/" + COURSE + "/attempts";
        http.perform(professorRequest(route)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].student_id").exists())
                .andExpect(jsonPath("$[0].challenge_id").exists())
                .andExpect(jsonPath("$[0].submitted_at").exists())
                .andExpect(jsonPath("$[0].late").exists());
        http.perform(professorRequest(route + "?status=SUBMITTED")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].student_id").value(SECOND_STUDENT.toString()))
                .andExpect(jsonPath("$[0].status").value("SUBMITTED"));
        http.perform(professorRequest(route + "?status=COMPLETED")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].score").value(70.0));
    }

    @Test
    @DisplayName("A course above one roster page is read page by page and summarized whole")
    void courseLargerThanOneRosterPageIsPagedInsteadOfRejected() throws Exception {
        int students = CourseGradeFilters.MAX_ROSTER_PAGE_SIZE + 5;
        for (int index = 0; index < students; index++) {
            UUID student = UUID.randomUUID();
            UUID attempt = seedAttempt(student, mandatoryChallenge, mandatoryVersion,
                    ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
            seedResult(attempt, "75.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        }

        Set<String> seen = new HashSet<>();
        for (int page = 0; page < 2; page++) {
            String body = http.perform(professorRequest(GRADES + "?page=" + page)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.total_elements").value(students))
                    .andExpect(jsonPath("$.content.length()")
                            .value(page == 0 ? CourseGradeFilters.MAX_ROSTER_PAGE_SIZE : 5))
                    .andReturn().getResponse().getContentAsString();
            List<String> ids = JsonPath.read(body, "$.content[*].student_id");
            seen.addAll(ids);
        }
        assertThat(seen).hasSize(students);
        http.perform(professorRequest(GRADES + "/matrix?page=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(students))
                .andExpect(jsonPath("$.rows.length()").value(5));
        http.perform(professorRequest(GRADES + "/summary")).andExpect(status().isOk())
                .andExpect(jsonPath("$.students.total").value(students))
                .andExpect(jsonPath("$.students.approved").value(students));
    }

    @Test
    @DisplayName("The pending queue pages with a total that lets the caller read every attempt")
    void pendingQueuePagesWithItsTotal() throws Exception {
        for (UUID student : List.of(FIRST_STUDENT, SECOND_STUDENT, THIRD_STUDENT)) {
            seedAttempt(student, mandatoryChallenge, mandatoryVersion,
                    ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED, 1, false, LAST_ACTIVITY);
        }

        String route = "/api/engine-challenge/courses/" + COURSE + "/attempts?size=2&page=";
        http.perform(professorRequest(route + 0)).andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"))
                .andExpect(jsonPath("$.length()").value(2));
        http.perform(professorRequest(route + 1)).andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("The pending queue keeps the newest start first when no order is asked")
    void pendingQueueKeepsTheNewestStartFirst() throws Exception {
        LocalDateTime firstStart = LocalDateTime.of(2026, 10, 2, 10, 0);
        UUID first = seedQueueAttempt(FIRST_STUDENT, AttemptStatus.SUBMITTED, firstStart, firstStart.plusMinutes(10));
        UUID second = seedQueueAttempt(SECOND_STUDENT, AttemptStatus.SUBMITTED,
                firstStart.plusDays(1), firstStart.plusDays(1).plusMinutes(10));
        UUID third = seedQueueAttempt(THIRD_STUDENT, AttemptStatus.SUBMITTED,
                firstStart.plusDays(2), firstStart.plusDays(2).plusMinutes(10));

        String body = http.perform(professorRequest(QUEUE)).andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"))
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$[*].attempt_id"))
                .containsExactly(third.toString(), second.toString(), first.toString());
    }

    @Test
    @DisplayName("Delivery order corrects the oldest submission first and leaves unsubmitted attempts last")
    void pendingQueueSortsByDeliveryWhenAsked() throws Exception {
        LocalDateTime firstStart = LocalDateTime.of(2026, 10, 2, 10, 0);
        UUID first = seedQueueAttempt(FIRST_STUDENT, AttemptStatus.SUBMITTED, firstStart, firstStart.plusMinutes(10));
        UUID second = seedQueueAttempt(SECOND_STUDENT, AttemptStatus.SUBMITTED,
                firstStart.plusDays(1), firstStart.plusDays(1).plusMinutes(10));
        UUID third = seedQueueAttempt(THIRD_STUDENT, AttemptStatus.SUBMITTED,
                firstStart.plusDays(2), firstStart.plusDays(2).plusMinutes(10));
        UUID unsubmitted = seedQueueAttempt(UUID.randomUUID(), AttemptStatus.STARTED,
                firstStart.plusDays(3), null);

        String body = http.perform(professorRequest(QUEUE + "?status=STARTED,SUBMITTED&sort=submitted_at_asc"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "4"))
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$[*].attempt_id")).containsExactly(
                first.toString(), second.toString(), third.toString(), unsubmitted.toString());
    }

    @Test
    @DisplayName("An unknown order is a validation error")
    void unknownOrderIsAValidationError() throws Exception {
        http.perform(professorRequest(QUEUE + "?sort=started_at_asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED))
                .andExpect(jsonPath("$.errors[0].field").value("sort"))
                .andExpect(jsonPath("$.errors[0].params.allowed[0]").value("submitted_at_asc"));
    }

    @Test
    @DisplayName("Reading grades never writes the progress projection")
    void readingGradesNeverWritesTheProgressProjection() throws Exception {
        UUID attempt = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(attempt, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));

        http.perform(professorRequest(GRADES + scope())).andExpect(status().isOk());
        http.perform(professorRequest(GRADES + "/matrix" + scope())).andExpect(status().isOk());
        http.perform(professorRequest(STUDENTS + FIRST_STUDENT + "/grade" + scope()))
                .andExpect(status().isOk());
        http.perform(studentRequest(STUDENTS + "me/grade" + scope(), FIRST_STUDENT))
                .andExpect(status().isOk());

        assertThat(projectionRows()).isZero();
    }

    @Test
    @DisplayName("A course without challenges answers NOT_STARTED rows without failing")
    void unknownCourseAnswersEmptyRows() throws Exception {
        when(courseAccess.belongsToProfessor(AUTHOR, OTHER_COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        String route = "/api/engine-challenge/courses/" + OTHER_COURSE + "/grades";

        http.perform(professorRequest(route + "?student_ids=" + THIRD_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("NOT_STARTED"))
                .andExpect(jsonPath("$.content[0].challenges_total").value(0))
                .andExpect(jsonPath("$.content[0].final_score").value(nullValue()));
    }

    @Test
    @DisplayName("A student cannot read another student's grade nor the pending queue")
    void studentCannotReadStaffViews() throws Exception {
        http.perform(studentRequest(STUDENTS + FIRST_STUDENT + "/grade", SECOND_STUDENT))
                .andExpect(status().isForbidden());
        http.perform(studentRequest("/api/engine-challenge/courses/" + COURSE + "/attempts", SECOND_STUDENT))
                .andExpect(status().isForbidden());
        http.perform(get(GRADES)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Student filters and individual views preserve the course mandatory challenges")
    void studentFiltersPreserveCourseMandatoryChallenges() throws Exception {
        UUID first = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(first, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        UUID second = seedAttempt(SECOND_STUDENT, untouchedChallenge, untouchedVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        AttemptEntity secondAttempt = attempts.findById(second).orElseThrow();
        secondAttempt.setIsMandatory(true);
        attempts.saveAndFlush(secondAttempt);
        seedResult(second, "80.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));

        http.perform(professorRequest(GRADES)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].mandatory_total").value(2))
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"));
        http.perform(professorRequest(GRADES + "?student_ids=" + FIRST_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].mandatory_total").value(2))
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"));
        http.perform(professorRequest(STUDENTS + FIRST_STUDENT + "/grade"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mandatory_total").value(2))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        http.perform(studentRequest(STUDENTS + "me/grade", FIRST_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mandatory_total").value(2))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        http.perform(studentRequest(STUDENTS + "me/grade/breakdown", FIRST_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.challenges[1].mandatory").value(true));
        http.perform(professorRequest(GRADES + "/matrix?student_ids=" + FIRST_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.challenges[1].mandatory").value(true));
    }

    @ParameterizedTest
    @EnumSource(value = ChallengeStatus.class, names = {"DRAFT", "ARCHIVED"})
    @DisplayName("Unattempted non-public challenges stay hidden from grade views")
    void unattemptedNonPublicChallengesStayHidden(ChallengeStatus challengeStatus) throws Exception {
        ChallengeEntity challenge = challenges.findById(mandatoryChallenge).orElseThrow();
        challenge.setStatus(challengeStatus);
        challenge.setArchivedAt(challengeStatus == ChallengeStatus.ARCHIVED ? FIRST_ACTIVITY : null);
        challenges.saveAndFlush(challenge);
        String challengeScope = "?challenge_ids=" + mandatoryChallenge;

        http.perform(studentRequest(STUDENTS + "me/grade/breakdown" + challengeScope, FIRST_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges.length()").value(0));
        http.perform(professorRequest(STUDENTS + FIRST_STUDENT + "/grade/breakdown" + challengeScope))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges.length()").value(0));
        http.perform(professorRequest(GRADES + "/matrix" + challengeScope))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges.length()").value(0));
    }

    @Test
    @DisplayName("An archived challenge remains visible through authorized course attempt history")
    void archivedChallengesRemainVisibleThroughAttemptHistory() throws Exception {
        UUID attempt = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(attempt, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        ChallengeEntity challenge = challenges.findById(mandatoryChallenge).orElseThrow();
        challenge.setStatus(ChallengeStatus.ARCHIVED);
        challenge.setArchivedAt(LAST_ACTIVITY);
        challenges.saveAndFlush(challenge);

        http.perform(studentRequest(STUDENTS + "me/grade/breakdown", FIRST_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[0].challenge_id").value(mandatoryChallenge.toString()))
                .andExpect(jsonPath("$.challenges[0].counted_score").value(70.0));
        http.perform(professorRequest(GRADES + "/matrix?student_ids=" + SECOND_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[0].challenge_id").value(mandatoryChallenge.toString()));
        http.perform(studentRequest(STUDENTS + "me/grade/breakdown", SECOND_STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges.length()").value(0));
    }

    @Test
    @DisplayName("A challenge passed only through an LLM attempt keeps its counted score and completes")
    void llmOnlyPassCountsForTheGrade() throws Exception {
        UUID llm = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.LLM, AttemptStatus.COMPLETED, null, false, FIRST_ACTIVITY);
        seedResult(llm, "80.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));

        http.perform(professorRequest(STUDENTS + FIRST_STUDENT + "/grade/breakdown" + scope()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[0].counted_attempt_id").value(llm.toString()))
                .andExpect(jsonPath("$.challenges[0].counted_score").value(80.0))
                .andExpect(jsonPath("$.challenges[0].verdict").value("PASSED"))
                .andExpect(jsonPath("$.challenges[0].status").value("COMPLETED"));
    }

    @Test
    @DisplayName("The breakdown orders numbered attempts first and other attempts chronologically")
    void breakdownOrdersAttempts() throws Exception {
        UUID second = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 2, false, LAST_ACTIVITY);
        seedResult(second, "80.00", AcademicResultStatus.PASSED, LAST_ACTIVITY.plusMinutes(5));
        UUID first = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(first, "70.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
        UUID llm = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.LLM, AttemptStatus.COMPLETED, null, false, LAST_ACTIVITY.plusMinutes(1));
        UUID recovery = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED, null, false, FIRST_ACTIVITY.plusMinutes(1));

        http.perform(professorRequest(STUDENTS + FIRST_STUDENT + "/grade/breakdown" + scope()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[0].attempts[0].attempt_id").value(first.toString()))
                .andExpect(jsonPath("$.challenges[0].attempts[1].attempt_id").value(second.toString()))
                .andExpect(jsonPath("$.challenges[0].attempts[2].attempt_id").value(recovery.toString()))
                .andExpect(jsonPath("$.challenges[0].attempts[3].attempt_id").value(llm.toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"grade", "grade/breakdown"})
    @DisplayName("Student grade routes ignore aggregation and threshold overrides")
    void studentGradeRoutesIgnorePolicyOverrides(String view) throws Exception {
        seedFailedMandatoryAndPassedOptional();
        String query = "?challenge_ids=" + mandatoryChallenge + "," + optionalChallenge
                + "&mandatory_challenge_ids=" + mandatoryChallenge + "&rule=AVERAGE_ALL&approval_threshold=0";

        for (String target : List.of("me", FIRST_STUDENT.toString())) {
            http.perform(studentRequest(STUDENTS + target + "/" + view + query, FIRST_STUDENT))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rule").value("AVERAGE_MANDATORY"))
                    .andExpect(jsonPath("$.approval_threshold").value(60))
                    .andExpect(jsonPath("$.final_score").value(50.0))
                    .andExpect(jsonPath("$.status").value("FAILED"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR", "ADMIN"})
    @DisplayName("Staff grade routes retain aggregation and threshold overrides")
    void staffGradeRoutesRetainPolicyOverrides(String role) throws Exception {
        seedFailedMandatoryAndPassedOptional();
        String query = "?challenge_ids=" + mandatoryChallenge + "," + optionalChallenge
                + "&mandatory_challenge_ids=" + mandatoryChallenge + "&rule=AVERAGE_ALL&approval_threshold=0";

        for (String view : List.of("grade", "grade/breakdown")) {
            http.perform(get(STUDENTS + FIRST_STUDENT + "/" + view + query)
                            .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, AUTHOR.toString())
                            .header(IdentityHeaders.USER_ROLES, role)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rule").value("AVERAGE_ALL"))
                    .andExpect(jsonPath("$.approval_threshold").value(0))
                    .andExpect(jsonPath("$.final_score").value(75.0))
                    .andExpect(jsonPath("$.status").value("APPROVED"));
        }
    }

    private void seedFailedMandatoryAndPassedOptional() {
        UUID first = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(first, "40.00", AcademicResultStatus.FAILED, FIRST_ACTIVITY.plusMinutes(5));
        UUID second = seedAttempt(FIRST_STUDENT, mandatoryChallenge, mandatoryVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 2, false, LAST_ACTIVITY);
        seedResult(second, "50.00", AcademicResultStatus.FAILED, LAST_ACTIVITY.plusMinutes(5));
        UUID optional = seedAttempt(FIRST_STUDENT, optionalChallenge, optionalVersion,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, 1, false, FIRST_ACTIVITY);
        seedResult(optional, "100.00", AcademicResultStatus.PASSED, FIRST_ACTIVITY.plusMinutes(5));
    }

    private String scope() {
        return SCOPE.formatted(mandatoryChallenge + "," + optionalChallenge + "," + untouchedChallenge,
                mandatoryChallenge + "," + untouchedChallenge,
                FIRST_STUDENT + "," + SECOND_STUDENT + "," + THIRD_STUDENT);
    }

    private SeededChallenge seedChallenge(
            String title, ChallengeType type, int retries, CountedAttempt counted) {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).authorId(AUTHOR).type(type).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(AUTHOR).createdAt(CREATED_AT).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId).versionNumber(1).title(title)
                .difficulty(ChallengeDifficulty.BASIC)
                .retries(retries).approvalThreshold(60).countedAttempt(counted)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
        return new SeededChallenge(challengeId, versionId);
    }

    private UUID seedAttempt(
            UUID studentId,
            UUID challengeId,
            UUID versionId,
            ChallengeCategory category,
            AttemptStatus status,
            Integer attemptNumber,
            boolean late,
            LocalDateTime completedAt) {
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).studentId(studentId).challengeId(challengeId).challengeVersionId(versionId)
                .courseId(COURSE).category(category)
                .effectiveRetries(versions.findById(versionId).orElseThrow().getRetries())
                .status(status).attemptNumber(attemptNumber)
                .isLate(late).isMandatory(mandatoryChallenge.equals(challengeId))
                .correctionIdempotencyKey(UUID.randomUUID().toString())
                .startedAt(completedAt.minusMinutes(30)).submittedAt(completedAt.minusMinutes(1))
                .completedAt(status == AttemptStatus.COMPLETED ? completedAt : null)
                .resolutionDurationSeconds(1740L)
                .createdBy(studentId).createdAt(CREATED_AT).build());
        return attemptId;
    }

    private UUID seedQueueAttempt(
            UUID studentId, AttemptStatus status, LocalDateTime startedAt, LocalDateTime submittedAt) {
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).studentId(studentId).challengeId(mandatoryChallenge)
                .challengeVersionId(mandatoryVersion)
                .courseId(COURSE).category(ChallengeCategory.NORMAL)
                .effectiveRetries(versions.findById(mandatoryVersion).orElseThrow().getRetries())
                .status(status).attemptNumber(1)
                .isLate(false).isMandatory(true)
                .correctionIdempotencyKey(UUID.randomUUID().toString())
                .startedAt(startedAt).submittedAt(submittedAt)
                .createdBy(studentId).createdAt(CREATED_AT).build());
        return attemptId;
    }

    private void seedResult(
            UUID attemptId, String score, AcademicResultStatus status, LocalDateTime evaluatedAt) {
        results.saveAndFlush(AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId).status(status).score(new BigDecimal(score))
                .idempotencyKey(UUID.randomUUID().toString()).evaluatedAt(evaluatedAt)
                .createdBy(AUTHOR).createdAt(evaluatedAt).build());
    }

    private long projectionRows() {
        Long rows = jdbc.queryForObject("SELECT COUNT(*) FROM challenge_progress", Long.class);
        return rows == null ? 0 : rows;
    }

    private MockHttpServletRequestBuilder professorRequest(String path) {
        return get(path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, AUTHOR.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private MockHttpServletRequestBuilder studentRequest(String path, UUID studentId) {
        return get(path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, studentId.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    /** Identities of a seeded challenge and its academic version. */
    private record SeededChallenge(UUID challengeId, UUID versionId) {
    }
}
