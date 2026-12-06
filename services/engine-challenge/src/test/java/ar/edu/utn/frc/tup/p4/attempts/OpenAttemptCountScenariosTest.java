package ar.edu.utn.frc.tup.p4.attempts;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.controller.OpenAttemptCountController;
import ar.edu.utn.frc.tup.p4.attempts.service.OpenAttemptCountService;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** PostgreSQL and HTTP scenarios for the open attempt count that Cursos asks for (issue #125). */
@AutoConfigureMockMvc
@SpringBootTest(classes = {ChallengeWebFixture.class, OpenAttemptCountController.class,
        OpenAttemptCountService.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OpenAttemptCountScenariosTest {
    private static final UUID AUTHOR = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER_COURSE = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 20, 12, 0);
    private static final String ROUTE = "/api/engine-challenge/courses/%s/attempts/open-count";
    private static final String SCOPE = "MS,attempts.open.read";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(OpenAttemptCountScenariosTest.class);

    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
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
        version = publishedChallengeVersion("Open attempt count");
    }

    private ChallengeVersionEntity publishedChallengeVersion(String title) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(AUTHOR)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
        return versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title(title)
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2).approvalThreshold(60)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
    }

    @Test
    void challengeIdRestrictsTheCountToThatChallenge() throws Exception {
        ChallengeVersionEntity other = publishedChallengeVersion("Another challenge");
        attempt(COURSE, AttemptStatus.STARTED, null);
        attempt(COURSE, AttemptStatus.PENDING_MANUAL, null);
        attempt(other, COURSE, AttemptStatus.SUBMITTED, null);
        attempt(other, OTHER_COURSE, AttemptStatus.STARTED, null);

        http.perform(service(COURSE, SCOPE)).andExpect(jsonPath("$.open_count").value(3));
        http.perform(service(COURSE, SCOPE).param("challenge_id", version.getChallengeId().toString()))
                .andExpect(jsonPath("$.open_count").value(2));
        http.perform(service(COURSE, SCOPE).param("challenge_id", other.getChallengeId().toString()))
                .andExpect(jsonPath("$.open_count").value(1));
        http.perform(service(COURSE, SCOPE).param("challenge_id", UUID.randomUUID().toString()))
                .andExpect(jsonPath("$.open_count").value(0));
    }

    @Test
    void closedAndDeletedAttemptsOfTheChallengeAreNotCounted() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);
        attempt(COURSE, AttemptStatus.FAILED, null);
        attempt(COURSE, AttemptStatus.COMPLETED, null);
        attempt(COURSE, AttemptStatus.STARTED, CREATED_AT.plusDays(1));

        http.perform(service(COURSE, SCOPE).param("challenge_id", version.getChallengeId().toString()))
                .andExpect(jsonPath("$.open_count").value(1));
    }

    @Test
    void anInvalidChallengeIdIsABadRequest() throws Exception {
        http.perform(service(COURSE, SCOPE).param("challenge_id", "not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void countsEveryOpenStateAndNothingElse() throws Exception {
        for (AttemptStatus attemptStatus : AttemptStatus.values()) {
            attempt(COURSE, attemptStatus, null);
        }

        http.perform(service(COURSE, SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(5))
                .andExpect(jsonPath("$.openCount").doesNotExist());
    }

    @Test
    void countsOnlyTheRequestedCourseAndSkipsLogicallyDeletedAttempts() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);
        attempt(OTHER_COURSE, AttemptStatus.STARTED, null);
        attempt(OTHER_COURSE, AttemptStatus.PENDING_MANUAL, null);
        attempt(OTHER_COURSE, AttemptStatus.SUBMITTED, CREATED_AT.plusDays(1));

        http.perform(service(COURSE, SCOPE)).andExpect(jsonPath("$.open_count").value(1));
        http.perform(service(OTHER_COURSE, SCOPE)).andExpect(jsonPath("$.open_count").value(2));
    }

    @Test
    void anUnknownCourseHasNoOpenAttempts() throws Exception {
        http.perform(service(UUID.randomUUID(), SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(0));
    }

    @Test
    void requiresTheServiceScope() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);

        http.perform(get(ROUTE.formatted(COURSE)).param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isUnauthorized());
        http.perform(service(COURSE, "MS")).andExpect(status().isForbidden());
        http.perform(service(COURSE, "MS,challenges.catalog.read")).andExpect(status().isForbidden());
        http.perform(get(ROUTE.formatted(COURSE))
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
        http.perform(service(COURSE, SCOPE)).andExpect(status().isOk());
    }

    @Test
    void countsOnlyTheAttemptsOfTheCallersOrganization() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);
        attempt(COURSE, AttemptStatus.SUBMITTED, null);
        attemptOf(TestOrganizations.OTHER, version, COURSE, AttemptStatus.STARTED);
        attemptOf(TestOrganizations.OTHER, version, COURSE, AttemptStatus.PENDING_MANUAL);
        attemptOf(TestOrganizations.OTHER, version, COURSE, AttemptStatus.EVALUATING);

        http.perform(service(COURSE, SCOPE)).andExpect(jsonPath("$.open_count").value(2));
        http.perform(serviceOf(TestOrganizations.OTHER_ID, COURSE, SCOPE))
                .andExpect(jsonPath("$.open_count").value(3));
    }

    @Test
    void anotherOrganizationNeverSeesTheCountOfThisCourse() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);
        attempt(COURSE, AttemptStatus.PROVISIONING, null);

        http.perform(serviceOf(TestOrganizations.OTHER_ID, COURSE, SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(0));
    }

    @Test
    void theChallengeFilterStaysInsideTheOrganization() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);
        attemptOf(TestOrganizations.OTHER, version, COURSE, AttemptStatus.STARTED);
        attemptOf(TestOrganizations.OTHER, version, COURSE, AttemptStatus.SUBMITTED);
        String challenge = version.getChallengeId().toString();

        http.perform(service(COURSE, SCOPE).param("challenge_id", challenge))
                .andExpect(jsonPath("$.open_count").value(1));
        http.perform(serviceOf(TestOrganizations.OTHER_ID, COURSE, SCOPE).param("challenge_id", challenge))
                .andExpect(jsonPath("$.open_count").value(2));
    }

    @Test
    void anUnknownOrganizationCountsNothing() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);

        http.perform(serviceOf(UUID.randomUUID().toString(), COURSE, SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(0));
    }

    @Test
    void withoutTheOrganizationTheCountIsRefusedInsteadOfCrossingOrganizations() throws Exception {
        attempt(COURSE, AttemptStatus.STARTED, null);
        attemptOf(TestOrganizations.OTHER, version, COURSE, AttemptStatus.STARTED);

        http.perform(get(ROUTE.formatted(COURSE))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "community-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, SCOPE))
                .andExpect(status().isNotFound());
        http.perform(get(ROUTE.formatted(COURSE))
                        .param("organization_id", "not-a-uuid")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .header(IdentityHeaders.SERVICE_SCOPES, SCOPE))
                .andExpect(status().isBadRequest());
    }

    private void attempt(UUID courseId, AttemptStatus attemptStatus, LocalDateTime deletedAt) {
        attempt(version, courseId, attemptStatus, deletedAt);
    }

    private void attemptOf(UUID organization, ChallengeVersionEntity challengeVersion, UUID courseId,
            AttemptStatus attemptStatus) {
        save(organization, challengeVersion, courseId, attemptStatus, null);
    }

    private void attempt(ChallengeVersionEntity challengeVersion, UUID courseId, AttemptStatus attemptStatus,
            LocalDateTime deletedAt) {
        save(TestOrganizations.TEST_ORGANIZATION, challengeVersion, courseId, attemptStatus, deletedAt);
    }

    private void save(UUID organization, ChallengeVersionEntity challengeVersion, UUID courseId,
            AttemptStatus attemptStatus, LocalDateTime deletedAt) {
        boolean closed = attemptStatus == AttemptStatus.COMPLETED || attemptStatus == AttemptStatus.FAILED;
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(organization).id(UUID.randomUUID()).studentId(UUID.randomUUID())
                .challengeId(challengeVersion.getChallengeId()).challengeVersionId(challengeVersion.getId())
                .courseId(courseId)
                .nodeId(UUID.randomUUID()).category(ChallengeCategory.NORMAL).attemptNumber(1)
                .status(attemptStatus)
                .startedAt(attemptStatus == AttemptStatus.PROVISIONING ? null : CREATED_AT)
                .completedAt(closed ? CREATED_AT : null)
                .closureReason(attemptStatus == AttemptStatus.FAILED ? "CANCELLED" : null)
                .deletedAt(deletedAt)
                .createdBy(AUTHOR).createdAt(CREATED_AT).build());
    }

    private MockHttpServletRequestBuilder service(UUID courseId, String scopes) {
        return serviceOf(TestOrganizations.TEST_ORGANIZATION_ID, courseId, scopes);
    }

    private MockHttpServletRequestBuilder serviceOf(String organization, UUID courseId, String scopes) {
        return get(ROUTE.formatted(courseId))
                .param("organization_id", organization)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "course-service")
                .header(IdentityHeaders.ORGANIZATION_ID, organization)
                .header(IdentityHeaders.SERVICE_SCOPES, scopes);
    }
}
