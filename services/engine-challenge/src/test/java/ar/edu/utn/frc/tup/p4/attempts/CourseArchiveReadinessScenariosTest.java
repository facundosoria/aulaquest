package ar.edu.utn.frc.tup.p4.attempts;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.controller.CourseArchiveReadinessController;
import ar.edu.utn.frc.tup.p4.attempts.service.CourseArchiveReadinessService;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** PostgreSQL and HTTP contract coverage for the Cursos archive-readiness check. */
@AutoConfigureMockMvc
@SpringBootTest(classes = {ChallengeWebFixture.class, CourseArchiveReadinessController.class,
        CourseArchiveReadinessService.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CourseArchiveReadinessScenariosTest {
    private static final UUID AUTHOR = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 20, 12, 0);
    private static final String ROUTE = "/api/engine-challenge/courses/%s/archive-readiness";
    private static final String SCOPES = "MS,attempts.archive.read";
    private static final BigDecimal SCORE = new BigDecimal("80.00");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(CourseArchiveReadinessScenariosTest.class);

    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired MockMvc http;

    private ChallengeVersionEntity version;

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
    void cleanDatabase() {
        jdbc.execute("TRUNCATE attempt, challenge_version, challenge CASCADE");
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(AUTHOR)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
        version = versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title("Archive readiness")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2).approvalThreshold(60)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
    }

    @Test
    void cohortWithoutAttemptsIsReadyEvenWithAnUnstartedChallenge() throws Exception {
        expectSummary(COURSE, true, 0, 0, 0);
    }

    @Test
    void countsOnlyAttemptsInTheRequestedOrganization() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, ChallengeCategory.NORMAL, true);
        UUID otherOrganization = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(otherOrganization).id(challengeId)
                .authorId(AUTHOR).type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
        ChallengeVersionEntity otherVersion = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1).title("Other organization")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2).approvalThreshold(60)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(otherOrganization).id(UUID.randomUUID())
                .studentId(UUID.randomUUID()).challengeId(challengeId).challengeVersionId(otherVersion.getId())
                .courseId(COURSE).status(AttemptStatus.COMPLETED).category(ChallengeCategory.NORMAL)
                .attemptNumber(1).startedAt(CREATED_AT).createdAt(CREATED_AT).createdBy(AUTHOR).build());
        http.perform(service(COURSE, "course-service", SCOPES))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(1))
                .andExpect(jsonPath("$.missing_score_count").value(0));
        http.perform(get(ROUTE.formatted(COURSE))
                        .queryParam("organization_id", otherOrganization.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, otherOrganization.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, SCOPES))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(0))
                .andExpect(jsonPath("$.missing_score_count").value(1))
                .andExpect(jsonPath("$.ready").value(false));
    }

    @Test
    void unknownCohortIsReadyAndOtherCohortsDoNotAffectIt() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, ChallengeCategory.NORMAL, true);
        attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true);
        expectSummary(UUID.randomUUID(), true, 0, 0, 0);
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class,
            names = {"PROVISIONING", "STARTED", "SUBMITTED", "EVALUATING", "PENDING_MANUAL"})
    void everyOpenStateBlocksArchival(AttemptStatus state) throws Exception {
        attempt(COURSE, state, ChallengeCategory.NORMAL, true);
        expectSummary(COURSE, false, 1, 0, 0);
    }

    @ParameterizedTest
    @EnumSource(value = AcademicResultStatus.class, names = {"PASSED", "FAILED"})
    void scoredAcademicVerdictsAreDefinitiveIncludingAGradedFailure(AcademicResultStatus verdict) throws Exception {
        UUID id = attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true);
        result(id, verdict, SCORE, null);
        expectSummary(COURSE, true, 0, 0, 1);
    }

    @Test
    void missingRowsNullScoresPendingVerdictsAndDeletedResultsBlockArchival() throws Exception {
        attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true);
        result(attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true),
                AcademicResultStatus.PASSED, null, null);
        result(attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true),
                AcademicResultStatus.PENDING, SCORE, null);
        result(attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true),
                AcademicResultStatus.PASSED, SCORE, CREATED_AT);
        result(attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true),
                AcademicResultStatus.PASSED, SCORE, null);
        expectSummary(COURSE, false, 0, 4, 1);
    }

    @Test
    void exceptionalFailedClosuresDoNotRequireAScore() throws Exception {
        attempt(COURSE, AttemptStatus.FAILED, ChallengeCategory.NORMAL, true);
        expectSummary(COURSE, true, 0, 0, 0);
    }

    @ParameterizedTest
    @EnumSource(ChallengeCategory.class)
    void recoveryAndLlmFollowTheSameReadinessRulesAsNormal(ChallengeCategory category) throws Exception {
        UUID open = attempt(COURSE, AttemptStatus.SUBMITTED, category, true);
        UUID completed = attempt(COURSE, AttemptStatus.COMPLETED, category, true);
        expectSummary(COURSE, false, 1, 1, 0);
        result(completed, AcademicResultStatus.PASSED, SCORE, null);
        expectSummary(COURSE, false, 1, 0, 1);
        jdbc.update("UPDATE attempt SET status = 'FAILED' WHERE id = ?", open);
        expectSummary(COURSE, true, 0, 0, 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void optionalAndMandatoryAttemptsBothRequireDefinitiveScores(boolean mandatory) throws Exception {
        UUID id = attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, mandatory);
        expectSummary(COURSE, false, 0, 1, 0);
        result(id, AcademicResultStatus.PASSED, SCORE, null);
        expectSummary(COURSE, true, 0, 0, 1);
    }

    @Test
    void logicallyDeletedAttemptsAndTheirResultsAreExcluded() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, ChallengeCategory.NORMAL, true);
        attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true);
        result(attempt(COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, true),
                AcademicResultStatus.PASSED, SCORE, null);
        jdbc.update("UPDATE attempt SET deleted_at = ? WHERE course_id = ?", CREATED_AT, COURSE);
        expectSummary(COURSE, true, 0, 0, 0);
    }

    @Test
    void requiresCoursesServiceIdentityAndTheArchiveScope() throws Exception {
        http.perform(get(ROUTE.formatted(COURSE))).andExpect(status().isUnauthorized());
        http.perform(service(COURSE, "course-service", "MS")).andExpect(status().isForbidden());
        http.perform(service(COURSE, "course-service", "MS,attempts.open.read"))
                .andExpect(status().isForbidden());
        http.perform(service(COURSE, "other-service", SCOPES)).andExpect(status().isForbidden());
        http.perform(get(ROUTE.formatted(COURSE))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN,MS,attempts.archive.read")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
        http.perform(get(ROUTE.formatted(COURSE))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_SCOPES, SCOPES))
                .andExpect(status().isUnauthorized());
        expectSummary(COURSE, true, 0, 0, 0);
    }

    @Test
    void infrastructureFailureReturns503InsteadOfReadyOrLeakingDatabaseDetails() throws Exception {
        jdbc.execute("ALTER TABLE attempt RENAME TO unavailable_attempt");
        try {
            http.perform(service(COURSE, "course-service", SCOPES))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"))
                    .andExpect(jsonPath("$.detail").value("A required service is temporarily unavailable."))
                    .andExpect(jsonPath("$.ready").doesNotExist());
        } finally {
            jdbc.execute("ALTER TABLE unavailable_attempt RENAME TO attempt");
        }
    }

    private void expectSummary(UUID course, boolean ready, long open, long missing, long completed) throws Exception {
        http.perform(service(course, "course-service", SCOPES))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"course_id":"%s","ready":%s,"open_count":%d,
                         "missing_score_count":%d,"completed_result_count":%d}
                        """.formatted(course, ready, open, missing, completed), JsonCompareMode.STRICT));
    }

    private UUID attempt(UUID course, AttemptStatus state, ChallengeCategory category, boolean mandatory) {
        UUID id = UUID.randomUUID();
        boolean closed = state == AttemptStatus.COMPLETED || state == AttemptStatus.FAILED;
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).studentId(UUID.randomUUID())
                .challengeId(version.getChallengeId()).challengeVersionId(version.getId()).courseId(course)
                .nodeId(UUID.randomUUID()).category(category).isMandatory(mandatory)
                .attemptNumber(category == ChallengeCategory.NORMAL ? 1 : null).status(state)
                .startedAt(state == AttemptStatus.PROVISIONING ? null : CREATED_AT)
                .completedAt(closed ? CREATED_AT : null)
                .closureReason(state == AttemptStatus.FAILED ? "CANCELLED" : null)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
        return id;
    }

    private void result(UUID attempt, AcademicResultStatus verdict, BigDecimal score, LocalDateTime deletedAt) {
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(attempt)
                .status(verdict).score(score).idempotencyKey(attempt.toString()).createdBy(AUTHOR)
                .createdAt(CREATED_AT).evaluatedAt(CREATED_AT).deletedAt(deletedAt).build());
    }

    private MockHttpServletRequestBuilder service(UUID course, String identity, String scopes) {
        return get(ROUTE.formatted(course))
                .queryParam("organization_id", TestOrganizations.TEST_ORGANIZATION_ID)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, identity)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .header(IdentityHeaders.SERVICE_SCOPES, scopes);
    }
}
