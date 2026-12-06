package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Executes permission decisions and real use cases together, without the matrix's stand-in advice. */
@SpringBootTest(classes = EngineTestConfiguration.class, properties = {
    "authz.mode=on",
    "spring.datasource.url=jdbc:h2:mem:permission-resources;DB_CLOSE_ON_EXIT=FALSE",
    "spring.kafka.listener.auto-startup=false",
    "app.outbox.publisher-enabled=false",
    "app.correction.expiration-enabled=false",
    "app.administration.events-enabled=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false",
    "springdoc.swagger-ui.enabled=false"
})
@AutoConfigureMockMvc
@DirtiesContext
class PermissionResourceHttpTest {
    private static final String API = "/api/engine-challenge";

    @Autowired
    private MockMvc http;
    @Autowired
    private AttemptRepository attempts;
    @Autowired
    private AttemptResultRepository results;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private PermissionCache permissionCache;
    @MockitoBean
    private PermissionSource permissions;
    @MockitoBean
    private CourseAccessClient courses;
    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    private UUID caller;
    private UUID challenge;
    private UUID attempt;
    private UUID course;

    @BeforeEach
    void seed() {
        caller = UUID.randomUUID();
        challenge = UUID.randomUUID();
        attempt = UUID.randomUUID();
        course = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().id(challenge).organizationId(TestOrganizations.TEST_ORGANIZATION)
                .authorId(caller).type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(caller).createdAt(now).build());
        ChallengeVersionEntity pinned = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challenge).versionNumber(1)
                .title("Test challenge").description("Test description").difficulty(ChallengeDifficulty.BASIC)
                .retries(1).approvalThreshold(60).createdBy(caller).createdAt(now).build());
        attempts.saveAndFlush(AttemptEntity.builder().id(attempt).organizationId(TestOrganizations.TEST_ORGANIZATION)
                .challengeId(challenge).challengeVersionId(pinned.getId()).studentId(UUID.randomUUID())
                .courseId(course).attemptNumber(1)
                .category(ChallengeCategory.NORMAL).status(AttemptStatus.STARTED).startedAt(now)
                .createdBy(caller).createdAt(now).build());
        grant(Set.of());
    }

    @Test
    void aLooseAttemptPermissionDoesNotBypassCourseAssignment() throws Exception {
        grant(Set.of("engine-challenge.attempt.read"));
        for (String path : resultPaths()) {
            http.perform(as("GESTOR", path)).andExpect(status().isForbidden());
        }
        when(courses.belongsToProfessor(caller, course, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        for (String path : resultPaths()) {
            http.perform(as("GESTOR", path)).andExpect(status().isOk());
        }
    }

    @Test
    void anAdministratorWithPermissionStillReadsWithoutCourseAssignment() throws Exception {
        grant(Set.of("engine-challenge.attempt.read"));
        for (String path : resultPaths()) {
            http.perform(as("ADMIN", path)).andExpect(status().isOk());
        }
    }

    @Test
    void aStudentWithPermissionStillCannotReadAnotherStudentsAttempt() throws Exception {
        grant(Set.of("engine-challenge.attempt.read"));
        for (String path : resultPaths()) {
            http.perform(as("STUDENT", path)).andExpect(status().isForbidden());
        }
    }

    @Test
    void aProfessorCannotReadRectificationHistoryWithoutItsPermission() throws Exception {
        when(courses.belongsToProfessor(caller, course, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        String path = "/challenges/" + challenge + "/intentos/" + attempt + "/rectificaciones";
        http.perform(as("PROFESSOR", path)).andExpect(status().isForbidden());
        grant(Set.of("engine-challenge.attempt.grade"));
        http.perform(as("PROFESSOR", path)).andExpect(status().isOk());
    }

    @Test
    void ownHistoryUsesTheCallerEvenWhenTheRoleIsProfessor() throws Exception {
        grant(Set.of("engine-challenge.my-attempt.read"));
        AttemptEntity own = attempts.findById(attempt).orElseThrow();
        own.setStudentId(caller);
        attempts.saveAndFlush(own);
        UUID foreign = UUID.randomUUID();
        UUID foreignChallenge = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().id(foreignChallenge)
                .organizationId(TestOrganizations.OTHER).authorId(caller).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED).currentVersion(1).createdBy(caller)
                .createdAt(LocalDateTime.now()).build());
        attempts.saveAndFlush(AttemptEntity.builder().id(foreign).organizationId(TestOrganizations.OTHER)
                .challengeId(foreignChallenge).studentId(caller).courseId(course).attemptNumber(1)
                .category(ChallengeCategory.NORMAL).status(AttemptStatus.STARTED)
                .startedAt(LocalDateTime.now()).createdBy(caller).createdAt(LocalDateTime.now()).build());

        String body = http.perform(as("PROFESSOR", "/attempts/me")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains(attempt.toString()).doesNotContain(foreign.toString());
    }

    @Test
    void administrativeRectificationReadsRequireOrganizationContext() throws Exception {
        grant(Set.of("engine-challenge.grade-revision.admin"));
        for (String path : List.of("/admin/rectifications", "/admin/rectifications/conflicts")) {
            http.perform(get(API + path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, caller.toString())
                            .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void ownHistoryKeepsPendingResultsHiddenForALoosePermission() throws Exception {
        grant(Set.of("engine-challenge.my-attempt.read"));
        AttemptEntity own = attempts.findById(attempt).orElseThrow();
        own.setStudentId(caller);
        own.setStatus(AttemptStatus.PENDING_MANUAL);
        attempts.saveAndFlush(own);
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(attempt)
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("80"))
                .idempotencyKey(UUID.randomUUID().toString()).createdBy(caller).build());

        http.perform(as("PROFESSOR", "/attempts/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].detail.attempt_id").value(attempt.toString()))
                .andExpect(jsonPath("$.content[0].detail.score").isEmpty())
                .andExpect(jsonPath("$.content[0].detail.verdict").isEmpty());

        own = attempts.findById(attempt).orElseThrow();
        own.setStatus(AttemptStatus.COMPLETED);
        attempts.saveAndFlush(own);
        http.perform(as("PROFESSOR", "/attempts/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].detail.score").value(80))
                .andExpect(jsonPath("$.content[0].detail.verdict").value("PASSED"));
    }

    private List<String> resultPaths() {
        return List.of("/challenges/" + challenge + "/intentos/" + attempt,
                "/attempts/" + attempt + "/summary", "/attempts/" + attempt + "/review");
    }

    private MockHttpServletRequestBuilder as(String role, String path) {
        return get(API + path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, caller.toString()).header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private void grant(Set<String> granted) {
        permissionCache.invalidateAll();
        when(permissions.load(any())).thenReturn(
                new PermissionSnapshot(caller, TestOrganizations.TEST_ORGANIZATION, 1, granted));
    }
}
