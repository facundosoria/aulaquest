package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.challenges.CourseParametersFixtures;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Proves with real PostgreSQL that refused authoring preflights persist no Motor row, and that a course cohort is stored once and never rewritten. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
            "spring.kafka.listener.auto-startup=false",
            "eureka.client.enabled=false",
            "app.outbox.publisher-enabled=false",
            "app.practical-challenge.reconciliation.enabled=false",
            "app.theoretical-challenge.reconciliation.enabled=false",
            "app.challenge.opening.enabled=false",
            "app.marketplace.copy.enabled=false"
        })
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
class ChallengeAuthoringEligibilityPersistenceTest {

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(ChallengeAuthoringEligibilityPersistenceTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @MockitoBean
    private GatewayPracticalChallengeClient practicalAuthoring;

    @MockitoBean
    private CourseParametersProvider courseParameters;

    @MockitoBean
    private CourseAccessClient courseAccess;

    @Autowired
    private ChallengeLifecycle lifecycle;
    @Autowired
    private ChallengeReads reads;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private OutboxEventRepository outbox;

    @BeforeEach
    void emptyAuthoringState() {
        outbox.deleteAll();
        versions.deleteAll();
        challenges.deleteAll();
        when(courseParameters.current()).thenReturn(CourseParametersFixtures.global(5));
    }

    @Test
    void missingCourseGitPersistsNoChallengeOrVersion() {
        UUID author = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(courseAccess.isEditorOf(author, cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(courseAccess.hasGitOrganization(cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThatThrownBy(() -> lifecycle.create(request("PRACTICAL", cohort.toString()), creator(author), null))
                .isInstanceOfSatisfying(PracticalAuthoringEligibilityException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("PRACTICAL_COURSE_GIT_NOT_CONFIGURED"));
        assertZeroAuthoringRows();
    }

    @Test
    @DisplayName("A confirmed 422 preflight rejection leaves zero challenge, version and outbox rows")
    void rejectedPracticalPreflightPersistsNothing() {
        UUID author = UUID.randomUUID();
        doThrow(PracticalAuthoringEligibilityException.gitNotConfigured())
                .when(practicalAuthoring).requireProfessorGitIdentity(author, TestOrganizations.TEST_ORGANIZATION);

        assertThatThrownBy(() -> lifecycle.create(request("PRACTICAL", null), new CurrentUser(author, false, TestOrganizations.TEST_ORGANIZATION), null))
                .isInstanceOf(PracticalAuthoringEligibilityException.class);

        assertZeroAuthoringRows();
    }

    @Test
    @DisplayName("An unavailable 503 preflight leaves zero challenge, version and outbox rows")
    void unavailablePracticalPreflightPersistsNothing() {
        UUID author = UUID.randomUUID();
        doThrow(PracticalAuthoringEligibilityException.unavailable(new IllegalStateException("timeout")))
                .when(practicalAuthoring).requireProfessorGitIdentity(author, TestOrganizations.TEST_ORGANIZATION);

        assertThatThrownBy(() -> lifecycle.create(request("PRACTICAL", null), new CurrentUser(author, false, TestOrganizations.TEST_ORGANIZATION), null))
                .isInstanceOf(PracticalAuthoringEligibilityException.class);

        assertZeroAuthoringRows();
    }

    @Test
    @DisplayName("An approved practical preflight persists the challenge and its initial version")
    void approvedPracticalPreflightPersistsChallengeAndVersion() {
        UUID author = UUID.randomUUID();
        Mockito.doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).when(practicalAuthoring).requireProfessorGitIdentity(author, TestOrganizations.TEST_ORGANIZATION);

        lifecycle.create(request("PRACTICAL", null), new CurrentUser(author, false, TestOrganizations.TEST_ORGANIZATION), null);

        assertThat(challenges.count()).isEqualTo(1);
        assertThat(versions.count()).isEqualTo(1);
        assertThat(outbox.count()).isZero();
        verify(practicalAuthoring).requireProfessorGitIdentity(author, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("A theoretical draft persists without consulting the practical preflight")
    void theoreticalDraftPersistsWithoutPracticalPreflight() {
        UUID author = UUID.randomUUID();

        lifecycle.create(request("THEORETICAL", null), new CurrentUser(author, false, TestOrganizations.TEST_ORGANIZATION), null);

        assertThat(challenges.count()).isEqualTo(1);
        assertThat(versions.count()).isEqualTo(1);
        assertThat(outbox.count()).isZero();
        verifyNoInteractions(practicalAuthoring);
    }

    @Test
    @DisplayName("A PROFESSOR of the course cohort creates a challenge that persists that cohort")
    void professorOfCohortPersistsCohortOwnership() {
        UUID author = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(courseAccess.isEditorOf(author, cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        lifecycle.create(request("THEORETICAL", cohort.toString()), creator(author), null);

        assertThat(challenges.findAll()).singleElement()
                .extracting(ChallengeEntity::getCourseCohortId).isEqualTo(cohort.toString());
    }

    @Test
    @DisplayName("A GESTOR of the course cohort creates a challenge that persists that cohort")
    void gestorOfCohortPersistsCohortOwnership() {
        UUID gestor = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(courseAccess.isEditorOf(gestor, cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        lifecycle.create(request("THEORETICAL", cohort.toString()), creator(gestor), null);

        assertThat(challenges.findAll()).singleElement()
                .extracting(ChallengeEntity::getCourseCohortId).isEqualTo(cohort.toString());
    }

    @Test
    @DisplayName("A cohort the author does not edit (READ_ONLY or no assignment) is refused with no rows")
    void nonEditorIsRefusedWithoutPersistence() {
        UUID author = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(courseAccess.isEditorOf(author, cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThatThrownBy(() -> lifecycle.create(request("THEORETICAL", cohort.toString()), creator(author), null))
                .isInstanceOf(CourseAccessDeniedException.class);

        assertZeroAuthoringRows();
    }

    @Test
    @DisplayName("When Courses cannot confirm the cohort, creation fails closed with no rows")
    void unavailableCoursesFailsClosedWithoutPersistence() {
        UUID author = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(courseAccess.isEditorOf(author, cohort, TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new CourseServiceUnavailableException(new IllegalStateException("timeout")));

        assertThatThrownBy(() -> lifecycle.create(request("THEORETICAL", cohort.toString()), creator(author), null))
                .isInstanceOf(CourseServiceUnavailableException.class);

        assertZeroAuthoringRows();
    }

    @Test
    @DisplayName("A course_cohort_id that is not a UUID is rejected with no rows")
    void malformedCohortIsRejectedWithoutPersistence() {
        assertThatThrownBy(() -> lifecycle.create(request("THEORETICAL", "not-a-uuid"), creator(UUID.randomUUID()), null))
                .isInstanceOf(ValidationException.class);

        assertZeroAuthoringRows();
    }

    @Test
    @DisplayName("Without a course cohort the draft keeps author-only ownership and Courses is not consulted")
    void draftWithoutCohortPersistsNullCohort() {
        lifecycle.create(request("THEORETICAL", null), creator(UUID.randomUUID()), null);

        assertThat(challenges.findAll()).singleElement()
                .extracting(ChallengeEntity::getCourseCohortId).isNull();
        verifyNoInteractions(courseAccess);
    }

    @Test
    @DisplayName("The practical authoring context exposes the course cohort that owns the challenge")
    void practicalAuthoringContextReturnsCohort() {
        UUID author = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(courseAccess.isEditorOf(author, cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(courseAccess.hasGitOrganization(cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        lifecycle.create(request("PRACTICAL", cohort.toString()), creator(author), null);

        var context = reads.practicalAuthoring(onlyChallenge().getId(), TestOrganizations.TEST_ORGANIZATION);

        assertThat(context.courseCohortId()).isEqualTo(cohort.toString());
        assertThat(context.authorId()).isEqualTo(author);
    }

    @Test
    @DisplayName("Editing a challenge never rewrites its course cohort")
    void editingKeepsCourseCohort() {
        UUID author = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        when(courseAccess.isEditorOf(author, cohort, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        lifecycle.create(request("THEORETICAL", cohort.toString()), creator(author), null);
        ChallengeEntity loaded = onlyChallenge();
        ReflectionTestUtils.setField(loaded, "courseCohortId", UUID.randomUUID().toString());
        loaded.setUpdatedAt(LocalDateTime.now());

        challenges.save(loaded);

        assertThat(onlyChallenge().getCourseCohortId()).isEqualTo(cohort.toString());
    }

    private ChallengeEntity onlyChallenge() {
        return challenges.findAll().get(0);
    }

    private static CurrentUser creator(UUID author) {
        return new CurrentUser(author, false, TestOrganizations.TEST_ORGANIZATION);
    }

    private void assertZeroAuthoringRows() {
        assertThat(challenges.count()).isZero();
        assertThat(versions.count()).isZero();
        assertThat(outbox.count()).isZero();
    }

    private static ChallengeCreateRequest request(String type, String courseCohortId) {
        return new ChallengeCreateRequest("Desafio", "Consigna", type, "BASIC", 2, 60, null, courseCohortId, null, null);
    }
}
