package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeListQuery;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeListResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalContentCopyException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentCopyResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCopyOperationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeCopyOperationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Proves copy-to-cohort against real PostgreSQL: version and provenance copied,
 * destination published, A3-A reuse, idempotent replay and the authorization matrix.
 * Teóricos and Prácticos are fakes; Courses counts its assignments.
 */
@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=false",
    "eureka.client.enabled=false",
    "app.outbox.publisher-enabled=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false",
    "app.challenge.opening.enabled=false",
    "app.challenge-copy.enabled=false",
    "app.challenge-copy.batch-size=50",
    "app.challenge-copy.base-delay-ms=5000",
    "app.challenge-copy.max-delay-ms=300000"
})
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
class ChallengeCopyPersistenceTest {

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(ChallengeCopyPersistenceTest.class);
    static final UUID ORGANIZATION = TestOrganizations.TEST_ORGANIZATION;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    /** Courses fake: teaching roles per user and cohort. */
    static final class FakeCourses implements CourseAccessClient {
        private final Map<String, String> roles = new ConcurrentHashMap<>();
        volatile boolean down;

        private final Map<UUID, UUID> cohortOrganizations = new ConcurrentHashMap<>();

        void assign(UUID user, UUID cohort, String role) {
            roles.put(user + "|" + cohort, role);
            cohortOrganizations.putIfAbsent(cohort, ORGANIZATION);
        }

        void register(UUID cohort, UUID organization) {
            cohortOrganizations.put(cohort, organization);
        }

        @Override
        public boolean belongsToOrganization(UUID courseId, UUID organizationId) {
            return organizationId.equals(cohortOrganizations.get(courseId));
        }

        @Override
        public Optional<String> activeTeachingRole(UUID userId, UUID courseCohortId, UUID organizationId) {
            if (down) {
                throw new ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException();
            }
            return Optional.ofNullable(roles.get(userId + "|" + courseCohortId));
        }

        @Override
        public boolean belongsToProfessor(UUID professorId, UUID courseId, UUID organizationId) {
            return activeTeachingRole(professorId, courseId, organizationId).isPresent();
        }

        @Override
        public boolean isEditorOf(UUID userId, UUID courseCohortId, UUID organizationId) {
            return activeTeachingRole(userId, courseCohortId, organizationId)
                    .map(role -> "PROFESSOR".equals(role) || "GESTOR".equals(role)).orElse(false);
        }

        @Override
        public boolean hasGitOrganization(UUID courseCohortId, UUID organizationId) {
            return true;
        }
    }

    @TestConfiguration
    static class FakeCoursesConfiguration {
        @Bean
        @Primary
        FakeCourses fakeCourses() {
            return new FakeCourses();
        }
    }

    @Autowired private FakeCourses courses;
    @Autowired private ChallengeCopyService copies;
    @Autowired private ChallengeReads reads;
    @Autowired private ChallengeRepository challenges;
    @Autowired private ChallengeVersionRepository versions;
    @Autowired private ChallengeCopyOperationRepository operations;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private GatewayTheoreticalChallengeClient theoretical;
    @MockitoBean private GatewayPracticalChallengeClient practical;
    @MockitoBean private CourseParametersProvider parameters;

    private final UUID author = UUID.randomUUID();
    private final UUID professor = UUID.randomUUID();
    private final UUID readOnly = UUID.randomUUID();
    private final UUID gestor = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();
    private final UUID sourceCohort = UUID.randomUUID();
    private final UUID destinationCohort = UUID.randomUUID();
    private final UUID otherCohort = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE challenge, attempt, outbox_event, practical_content_receipt CASCADE");
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(5));
        when(theoretical.contentExists(any(), any())).thenReturn(true);
        when(practical.contentExists(any(), any())).thenReturn(true);
        when(practical.hasActiveGradingPlan(any(), any())).thenReturn(false);
        TheoreticalContentDescriptorResponse descriptor = mock(TheoreticalContentDescriptorResponse.class);
        when(descriptor.sourceRevision()).thenReturn("rev-1");
        when(theoretical.describe(any(), any())).thenReturn(Optional.of(descriptor));
        when(theoretical.copyContent(any(), any(), any())).thenAnswer(invocation -> {
            TheoreticalContentCopyRequest request = invocation.getArgument(1);
            return new TheoreticalContentCopyResponse(request.newChallengeId(),
                    "content-" + request.newChallengeId(), request.targetProfessorId());
        });
        when(theoretical.findCopy(any(), any())).thenReturn(Optional.empty());
        when(practical.copyChallenge(any(), any())).thenAnswer(invocation -> {
            PracticalChallengeCopyRequest request = invocation.getArgument(0);
            return new PracticalChallengeCopyResponse(request.destinationChallengeId(),
                    "https://git.example/" + request.destinationChallengeId(), "source-repo", "abc123");
        });
        courses.assign(author, sourceCohort, "PROFESSOR");
        courses.assign(professor, sourceCohort, "PROFESSOR");
        courses.assign(professor, destinationCohort, "PROFESSOR");
        courses.assign(readOnly, sourceCohort, "PROFESSOR_READ_ONLY");
        courses.assign(readOnly, destinationCohort, "PROFESSOR_READ_ONLY");
        courses.assign(gestor, sourceCohort, "GESTOR");
        courses.assign(gestor, destinationCohort, "GESTOR");
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("A published challenge is copied into another cohort, published, and reused by A3-A")
    void copyPublishesProvenanceAndReusesCompletedOperation() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Binary search");

        ChallengeCopyService.CopyRequestResult first = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-0001");

        assertThat(first.operation().status()).isEqualTo(CopyOperationStatus.COMPLETED);
        assertThat(first.replayed()).isFalse();
        ChallengeEntity copy = challenges.findById(first.operation().destinationId()).orElseThrow();
        assertThat(copy.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(copy.getAuthorId()).isEqualTo(professor);
        assertThat(copy.getCourseCohortId()).isEqualTo(destinationCohort.toString());
        assertThat(copy.getSourceChallengeId()).isEqualTo(source);
        assertThat(copy.getSourceVersion()).isEqualTo(1);
        assertThat(copy.getSourceAuthorId()).isEqualTo(author);
        ChallengeVersionEntity copiedVersion = versions.findAll().stream()
                .filter(row -> row.getChallengeId().equals(copy.getId())).findFirst().orElseThrow();
        assertThat(copiedVersion.getTitle()).isEqualTo("Binary search");
        assertThat(copiedVersion.getContentReference()).isEqualTo(copy.getId().toString());
        assertThat(copiedVersion.getMandatory()).isNull();
        assertThat(copiedVersion.getDueDate()).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt WHERE challenge_id = ?", Integer.class,
                copy.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_progress WHERE challenge_id = ?",
                Integer.class, copy.getId())).isZero();

        ChallengeCopyService.CopyRequestResult again = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-0002");
        assertThat(again.replayed()).isTrue();
        assertThat(again.operation().destinationId()).isEqualTo(copy.getId());
        assertThat(operations.count()).isEqualTo(1);

        ChallengeCopyService.CopyRequestResult replay = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-0001");
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.operation().operationId()).isEqualTo(first.operation().operationId());

        ChallengeCopyService.CopyRequestResult sameCohort = copies.requestCopy(
                person(professor), source, sourceCohort, "copy-key-0003");
        assertThat(sameCohort.operation().status()).isEqualTo(CopyOperationStatus.COMPLETED);
        assertThat(sameCohort.operation().destinationId()).isNotEqualTo(copy.getId());
    }

    @Test
    @DisplayName("The same key with another destination is a conflict")
    void sameKeyWithAnotherDestinationIsConflict() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Key conflict");
        copies.requestCopy(person(professor), source, destinationCohort, "copy-key-1000");

        assertThatThrownBy(() -> copies.requestCopy(person(professor), source, otherCohort, "copy-key-1000"))
                .isInstanceOfSatisfying(ChallengeCopyException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("CHALLENGE_COPY_KEY_CONFLICT"));
    }

    @Test
    @DisplayName("A theoretical failure leaves a FAILED operation and archives the reserved destination")
    void theoreticalFailureLeavesFailedOperation() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Theory fails");
        doThrow(new TheoreticalContentCopyException(
                "THEORETICAL_COPY_REJECTED", HttpStatus.BAD_GATEWAY, "refused"))
                .when(theoretical).copyContent(anyString(), any(), any());

        assertThatThrownBy(() -> copies.requestCopy(person(professor), source, destinationCohort, "copy-key-2000"))
                .isInstanceOf(TheoreticalContentCopyException.class);

        ChallengeCopyOperationEntity operation = onlyOperation();
        assertThat(operation.getStatus()).isEqualTo(CopyOperationStatus.FAILED);
        assertThat(operation.getLastError()).isEqualTo("THEORETICAL_COPY_REJECTED");
        assertThat(challenges.findById(operation.getDestinationChallengeId()).orElseThrow().getStatus())
                .isEqualTo(ChallengeStatus.ARCHIVED);

        ChallengeCopyService.CopyRequestResult replay = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-2000");
        assertThat(replay.operation().status()).isEqualTo(CopyOperationStatus.FAILED);
        assertThat(replay.replayed()).isTrue();
    }

    @Test
    @DisplayName("A practical copy is published, and a refusing peer leaves FAILED with an archived destination")
    void practicalCopyAndPeerFailure() {
        UUID source = seed(ChallengeType.PRACTICAL, sourceCohort, author, "Practical copy");

        ChallengeCopyService.CopyRequestResult result = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-3000");
        assertThat(result.operation().status()).isEqualTo(CopyOperationStatus.COMPLETED);
        assertThat(challenges.findById(result.operation().destinationId()).orElseThrow().getStatus())
                .isEqualTo(ChallengeStatus.PUBLISHED);
        org.mockito.Mockito.verify(practical).copyChallenge(org.mockito.ArgumentMatchers.argThat(request ->
                destinationCohort.equals(request.destinationCourseCohortId())), any());

        doThrow(new PracticalChallengeCopyException(
                "PRACTICAL_COPY_REJECTED", HttpStatus.BAD_GATEWAY, "peer refused"))
                .when(practical).copyChallenge(any(), any());
        courses.assign(professor, otherCohort, "PROFESSOR");
        UUID second = seed(ChallengeType.PRACTICAL, sourceCohort, author, "Practical fails");
        assertThatThrownBy(() -> copies.requestCopy(person(professor), second, otherCohort, "copy-key-3001"))
                .isInstanceOf(PracticalChallengeCopyException.class);
        ChallengeCopyOperationEntity failed = operations.findAll().stream()
                .filter(row -> row.getSourceChallengeId().equals(second)).findFirst().orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(CopyOperationStatus.FAILED);
        assertThat(failed.getLastError()).isEqualTo("PRACTICAL_COPY_REJECTED");
        assertThat(challenges.findById(failed.getDestinationChallengeId()).orElseThrow().getStatus())
                .isEqualTo(ChallengeStatus.ARCHIVED);
    }

    @Test
    @DisplayName("A transient Tema 05 outage keeps the operation pending with backoff, then recovers")
    void practicalOutageRetriesAndRecovers() {
        UUID source = seed(ChallengeType.PRACTICAL, sourceCohort, author, "Practical outage");
        doThrow(new PracticalChallengeCopyException(
                "PRACTICAL_COPY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "down"))
                .when(practical).copyChallenge(any(), any());

        ChallengeCopyService.CopyRequestResult pending = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-4000");

        assertThat(pending.operation().status()).isEqualTo(CopyOperationStatus.PENDING);
        ChallengeCopyOperationEntity operation = onlyOperation();
        assertThat(operation.getRetryCount()).isEqualTo(1);
        assertThat(operation.getNextRetryAt()).isAfter(LocalDateTime.now());
        assertThat(copies.recoverDue()).isZero();

        doAnswer(invocation -> {
            PracticalChallengeCopyRequest request = invocation.getArgument(0);
            return new PracticalChallengeCopyResponse(request.destinationChallengeId(),
                    "https://git.example/" + request.destinationChallengeId(), "source-repo", "abc123");
        }).when(practical).copyChallenge(any(), any());
        due(operation);
        assertThat(copies.recoverDue()).isEqualTo(1);
        ChallengeCopyOperationEntity recovered = onlyOperation();
        assertThat(recovered.getStatus()).isEqualTo(CopyOperationStatus.COMPLETED);
        assertThat(challenges.findById(recovered.getDestinationChallengeId()).orElseThrow().getStatus())
                .isEqualTo(ChallengeStatus.PUBLISHED);
    }

    @Test
    @DisplayName("A second key for the same origin and cohort joins the copy that is still pending")
    void anotherKeyJoinsAPendingCopyInsteadOfReservingASecondDestination() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Double click");
        doThrow(new TheoreticalContentCopyException(
                "THEORETICAL_COPY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "timeout"))
                .when(theoretical).copyContent(anyString(), any(), any());

        ChallengeCopyService.CopyRequestResult first = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-6000");
        assertThat(first.operation().status()).isEqualTo(CopyOperationStatus.PENDING);

        ChallengeCopyService.CopyRequestResult second = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-6001");

        assertThat(second.replayed()).isTrue();
        assertThat(second.operation().operationId()).isEqualTo(first.operation().operationId());
        assertThat(operations.count()).isEqualTo(1);
        assertThat(challenges.findAll().stream()
                .filter(challenge -> source.equals(challenge.getSourceChallengeId())).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A colleague asking for the same copy gets an operation of their own, not one they cannot read")
    void aColleagueDoesNotJoinAnotherPersonsPendingCopy() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Two teachers");
        UUID colleague = UUID.randomUUID();
        courses.assign(colleague, sourceCohort, "PROFESSOR");
        courses.assign(colleague, destinationCohort, "PROFESSOR");
        doThrow(new TheoreticalContentCopyException(
                "THEORETICAL_COPY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "timeout"))
                .when(theoretical).copyContent(anyString(), any(), any());

        ChallengeCopyService.CopyRequestResult first = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-6100");
        ChallengeCopyService.CopyRequestResult second = copies.requestCopy(
                person(colleague), source, destinationCohort, "copy-key-6101");

        assertThat(second.operation().operationId()).isNotEqualTo(first.operation().operationId());
        assertThat(copies.operation(colleague, ORGANIZATION, second.operation().operationId())).isNotNull();
    }

    @Test
    @DisplayName("A theoretical unknown outcome is postponed and recovered by the worker")
    void theoreticalUnknownIsPostponedThenRecovered() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Theory unknown");
        doThrow(new TheoreticalContentCopyException(
                "THEORETICAL_COPY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "timeout"))
                .when(theoretical).copyContent(anyString(), any(), any());

        ChallengeCopyService.CopyRequestResult pending = copies.requestCopy(
                person(professor), source, destinationCohort, "copy-key-5000");

        assertThat(pending.operation().status()).isEqualTo(CopyOperationStatus.PENDING);
        ChallengeCopyOperationEntity operation = onlyOperation();
        assertThat(operation.getRetryCount()).isEqualTo(1);
        assertThat(operation.getNextRetryAt()).isAfter(LocalDateTime.now());

        doAnswer(invocation -> {
            TheoreticalContentCopyRequest request = invocation.getArgument(1);
            return new TheoreticalContentCopyResponse(request.newChallengeId(),
                    "content-" + request.newChallengeId(), request.targetProfessorId());
        }).when(theoretical).copyContent(anyString(), any(), any());
        due(operation);
        assertThat(copies.recoverDue()).isEqualTo(1);
        assertThat(onlyOperation().getStatus()).isEqualTo(CopyOperationStatus.COMPLETED);
    }

    @Test
    @DisplayName("An unexpected failure backs off instead of being re-driven, and fails after its attempts")
    void unexpectedFailureBacksOffThenFails() {
        UUID source = seed(ChallengeType.PRACTICAL, sourceCohort, author, "Practical defect");
        doThrow(new IllegalStateException("defect")).when(practical).copyChallenge(any(), any());
        assertThatThrownBy(() -> copies.requestCopy(person(professor), source, destinationCohort, "copy-key-6000"))
                .isInstanceOf(IllegalStateException.class);
        ChallengeCopyOperationEntity operation = onlyOperation();
        assertThat(operation.getStatus()).isEqualTo(CopyOperationStatus.PENDING);

        assertThat(copies.recoverDue()).isEqualTo(0);
        ChallengeCopyOperationEntity backedOff = onlyOperation();
        assertThat(backedOff.getRetryCount()).isEqualTo(1);
        assertThat(backedOff.getNextRetryAt()).isAfter(LocalDateTime.now());
        int calls = mockingDetailsCalls();
        assertThat(copies.recoverDue()).isZero();
        assertThat(mockingDetailsCalls()).isEqualTo(calls);

        jdbc.update("UPDATE challenge_copy_operation SET retry_count = ?", ChallengeCopyService.MAX_ATTEMPTS - 1);
        due(backedOff);
        copies.recoverDue();
        ChallengeCopyOperationEntity failed = onlyOperation();
        assertThat(failed.getStatus()).isEqualTo(CopyOperationStatus.FAILED);
        assertThat(failed.getLastError()).isEqualTo("CHALLENGE_COPY_RETRIES_EXHAUSTED");
        assertThat(challenges.findById(failed.getDestinationChallengeId()).orElseThrow().getStatus())
                .isEqualTo(ChallengeStatus.ARCHIVED);
        due(failed);
        assertThat(copies.recoverDue()).isZero();
    }

    @Test
    @DisplayName("Two concurrent requests with one idempotency key share one operation")
    void concurrentSameKeyRace() throws Exception {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Race");
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Callable<ChallengeCopyService.CopyRequestResult> call = () -> {
                start.await();
                return copies.requestCopy(person(professor), source, destinationCohort, "copy-key-7000");
            };
            java.util.concurrent.Future<ChallengeCopyService.CopyRequestResult> a = pool.submit(call);
            java.util.concurrent.Future<ChallengeCopyService.CopyRequestResult> b = pool.submit(call);
            start.countDown();
            ChallengeCopyService.CopyRequestResult first = a.get(30, java.util.concurrent.TimeUnit.SECONDS);
            ChallengeCopyService.CopyRequestResult second = b.get(30, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(first.operation().operationId()).isEqualTo(second.operation().operationId());
            assertThat(operations.count()).isEqualTo(1);
            assertThat(onlyOperation().getStatus()).isEqualTo(CopyOperationStatus.COMPLETED);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("The five profiles are allowed or refused as the copy rule states")
    void authorizationMatrix() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Matrix");
        UUID adminDestination = UUID.randomUUID();
        courses.assign(professor, otherCohort, "PROFESSOR");

        courses.register(adminDestination, ORGANIZATION);
        assertThatThrownBy(() -> copies.requestCopy(person(admin, true), source, adminDestination, "copy-admin-0001"))
                .isInstanceOfSatisfying(ChallengeCopyException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("CHALLENGE_COPY_DESTINATION_FORBIDDEN"));
        assertThat(copies.requestCopy(person(professor), source, destinationCohort, "copy-prof-0001")
                .operation().status()).isEqualTo(CopyOperationStatus.COMPLETED);
        assertThatThrownBy(() -> copies.requestCopy(person(gestor), source, otherCohort, "copy-gestor-0001"))
                .isInstanceOfSatisfying(ChallengeCopyException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("CHALLENGE_COPY_DESTINATION_FORBIDDEN"));
        assertThatThrownBy(() -> copies.requestCopy(person(readOnly), source, destinationCohort, "copy-ro-0001"))
                .isInstanceOfSatisfying(ChallengeCopyException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("CHALLENGE_COPY_SOURCE_FORBIDDEN"));
        assertThatThrownBy(() -> copies.requestCopy(person(stranger), source, destinationCohort, "copy-str-0001"))
                .isInstanceOfSatisfying(ChallengeCopyException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("CHALLENGE_COPY_SOURCE_FORBIDDEN"));

        UUID personal = seed(ChallengeType.THEORETICAL, null, author, "Personal");
        UUID personalDestination = UUID.randomUUID();
        courses.assign(author, personalDestination, "PROFESSOR");
        assertThat(copies.requestCopy(person(author), personal, personalDestination, "copy-author-0001")
                .operation().status()).isEqualTo(CopyOperationStatus.COMPLETED);
        assertThatThrownBy(() -> copies.requestCopy(person(professor), personal, destinationCohort, "copy-other-0001"))
                .isInstanceOfSatisfying(ChallengeCopyException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo("CHALLENGE_COPY_SOURCE_FORBIDDEN"));
    }

    @Test
    @DisplayName("A destination cohort of another organization or a missing one is 404 for every role, admin included")
    void destinationMustExistInTheCallerOrganization() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Isolation");
        UUID foreign = UUID.randomUUID();
        courses.register(foreign, TestOrganizations.OTHER);
        courses.assign(admin, foreign, "PROFESSOR");
        UUID missing = UUID.randomUUID();
        for (CurrentUser caller : new CurrentUser[] {person(professor), person(admin, true)}) {
            for (UUID destination : new UUID[] {foreign, missing}) {
                assertThatThrownBy(() -> copies.requestCopy(caller, source, destination,
                        "copy-iso-" + caller.id() + destination.toString().substring(0, 8)))
                        .isInstanceOfSatisfying(ChallengeCopyException.class, failure -> {
                            assertThat(failure.getCode()).isEqualTo("CHALLENGE_COPY_DESTINATION_NOT_FOUND");
                            assertThat(failure.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                        });
            }
        }
        assertThat(operations.count()).isZero();
    }

    @Test
    @DisplayName("A source of another organization is 404")
    void sourceOfAnotherOrganizationIsNotFound() {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().id(id).organizationId(TestOrganizations.OTHER)
                .authorId(author).courseCohortId(sourceCohort.toString()).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED).currentVersion(1).createdBy(author).createdAt(now).build());
        assertThatThrownBy(() -> copies.requestCopy(person(professor), id, destinationCohort, "copy-key-9000"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException.class);
        assertThatThrownBy(() -> copies.requestCopy(person(admin, true), id, destinationCohort, "copy-key-9001"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException.class);
    }

    @Test
    @DisplayName("The service catalog filters by cohort and organization, and keeps only published rows")
    void serviceCatalogFiltersByCohortAndOrganization() {
        seed(ChallengeType.THEORETICAL, sourceCohort, author, "Published A");
        seed(ChallengeType.THEORETICAL, otherCohort, author, "Published B");
        seed(ChallengeType.THEORETICAL, sourceCohort, author, "Draft A", ChallengeStatus.DRAFT);

        ChallengeListResponse all = reads.serviceCatalog(null, null, null, null, ORGANIZATION,
                PageRequest.of(0, 50));
        assertThat(all.content()).extracting(ChallengeResponse::title)
                .containsExactlyInAnyOrder("Published A", "Published B");

        ChallengeListResponse filtered = reads.serviceCatalog(null, null, null, sourceCohort.toString(),
                ORGANIZATION, PageRequest.of(0, 50));
        assertThat(filtered.content()).extracting(ChallengeResponse::title).containsExactly("Published A");

        ChallengeListResponse foreign = reads.serviceCatalog(null, null, null, sourceCohort.toString(),
                TestOrganizations.OTHER, PageRequest.of(0, 50));
        assertThat(foreign.content()).isEmpty();
    }

    @Test
    @DisplayName("The list exposes the cohort and the content flags for every profile")
    void listFlagsPerProfile() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Flags");

        assertFlags(source, person(author), true, true);
        assertFlags(source, person(professor), true, true);
        assertFlags(source, person(readOnly), true, false);
        assertFlags(source, person(gestor), true, true);
        assertFlags(source, person(stranger), false, false);
        assertFlags(source, person(admin, true), true, true);
    }

    @Test
    @DisplayName("The list still answers when Courses is down, reporting the cohort grants as unknown")
    void listDegradesWhenCoursesIsDown() {
        UUID source = seed(ChallengeType.THEORETICAL, sourceCohort, author, "Courses down");
        courses.down = true;
        try {
            ChallengeListResponse page = reads.list(null, ChallengeStatus.PUBLISHED, null, null,
                    new ChallengeListQuery(null, null, null, null, null), PageRequest.of(0, 50), person(professor));
            ChallengeResponse row = page.content().stream().filter(item -> item.id().equals(source))
                    .findFirst().orElseThrow();
            assertThat(row.canReadContent()).isNull();
            assertThat(row.canEditContent()).isNull();
        } finally {
            courses.down = false;
        }
    }

    private void assertFlags(UUID id, CurrentUser viewer, boolean read, boolean edit) {
        ChallengeListResponse page = reads.list(null, ChallengeStatus.PUBLISHED, null, null,
                new ChallengeListQuery(null, null, null, null, null), PageRequest.of(0, 50), viewer);
        ChallengeResponse row = page.content().stream().filter(item -> item.id().equals(id))
                .findFirst().orElseThrow();
        assertThat(row.courseCohortId()).isEqualTo(sourceCohort.toString());
        assertThat(row.canReadContent()).isEqualTo(read);
        assertThat(row.canEditContent()).isEqualTo(edit);
    }

    private UUID seed(ChallengeType type, UUID cohort, UUID creator, String title) {
        return seed(type, cohort, creator, title, ChallengeStatus.PUBLISHED);
    }

    private UUID seed(ChallengeType type, UUID cohort, UUID creator, String title, ChallengeStatus status) {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().id(id).organizationId(ORGANIZATION)
                .authorId(creator).courseCohortId(cohort == null ? null : cohort.toString())
                .type(type).status(status).currentVersion(1).createdBy(creator)
                .createdAt(now).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id)
                .versionNumber(1).title(title).description("Statement")
                .difficulty(ChallengeDifficulty.MEDIUM).contentReference("content-" + id)
                .retries(2).approvalThreshold(60).createdBy(creator).createdAt(now).build());
        return id;
    }

    private void due(ChallengeCopyOperationEntity operation) {
        jdbc.update("UPDATE challenge_copy_operation SET next_retry_at = now() - interval '1 minute' WHERE id = ?",
                operation.getId());
    }

    private int mockingDetailsCalls() {
        return org.mockito.Mockito.mockingDetails(practical).getInvocations().size();
    }

    private ChallengeCopyOperationEntity onlyOperation() {
        return operations.findAll().stream().findFirst().orElseThrow();
    }

    private static CurrentUser person(UUID id) {
        return person(id, false);
    }

    private static CurrentUser person(UUID id, boolean admin) {
        return new CurrentUser(id, admin, ORGANIZATION);
    }
}
