package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleReservation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningService;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningContinuation;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningTransactions;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningSweep;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus.State;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResponse;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * PostgreSQL scenarios for asynchronous practical provisioning (engine#293).
 *
 * <p>The worker that schedules {@code PracticalProvisioningSweep} belongs to
 * {@code EngineBackground}, which this fixture deliberately does not import: every
 * scenario drives the opening request or the sweep explicitly.
 */
@SuppressWarnings("PMD.CommentSize")
@AutoConfigureMockMvc
@SpringBootTest(
        classes = {ChallengeWebFixture.class, AttemptConfiguration.class},
        properties = "app.attempts.async-provisioning.enabled=true")
@Import(AsyncPracticalProvisioningScenariosTest.ClockOverride.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AsyncPracticalProvisioningScenariosTest {
    private static final UUID STUDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID NODE = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 20, 12, 0);
    private static final String OPEN_ROUTE = "/api/engine-challenge/challenges/%s/intentos";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AsyncPracticalProvisioningScenariosTest.class);

    private static final MutableClock CLOCK = new MutableClock(Instant.now());

    @TestConfiguration
    static class ClockOverride {
        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired PracticalContentReceiptRepository receipts;
    @Autowired OutboxEventRepository outboxEvents;
    @Autowired AttemptOpeningService service;
    @Autowired PracticalProvisioningContinuation continuation;
    @Autowired PracticalProvisioningTransactions checkpoints;
    @Autowired AttemptExceptionalClosure closure;
    @Autowired AsyncProvisioningProperties asyncProperties;
    @Autowired MockMvc http;
    @MockitoBean AttemptOpeningOperations operations;
    @MockitoBean GatewayTheoreticalChallengeClient theoretical;
    @MockitoBean GatewayPracticalChallengeClient practical;
    @MockitoBean CourseParametersProvider parameters;
    @MockitoBean CourseAiClient courseAiClient;
    @MockitoBean PublicationRevisionGate publicationRevision;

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
        CLOCK.set(Instant.now());
        jdbc.execute("TRUNCATE practical_content_receipt, attempt, challenge_version, challenge, outbox_event CASCADE");
        when(publicationRevision.isPublicationUsable(any())).thenReturn(true);
        when(courseAiClient.isAiEnabled(any(), any())).thenReturn(true);
        when(parameters.current()).thenReturn(rewardParameters());
        when(parameters.forCourse(any(UUID.class), any())).thenReturn(rewardParameters());
        when(operations.checkEligibility(any(), any(), any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null);
        });
        when(operations.theoreticalContentExists(any(), any())).thenReturn(false);
        when(operations.reserve(any())).thenAnswer(invocation -> {
            return new ReservationOutcome(null, List.of());
        });
        when(operations.reserve(any(), any(), any())).thenAnswer(invocation -> {
            return new ReservationOutcome(null, List.of());
        });
        when(operations.releasePractical(any(), anyInt(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeReservationClient
                        .ReservationRelease(invocation.getArgument(0, AttemptProvisioningContext.class).attemptId(),
                                invocation.getArgument(1, Integer.class), false));
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            return null;
        }).when(operations).provision(any());
        when(operations.provisionPracticalAsync(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return provisioningStatus();
        });
        when(operations.practicalProvisioningStatus(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return provisioningStatus();
        });
        when(operations.activatePractical(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0, AttemptProvisioningContext.class);
            return new ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse(
                    context == null ? UUID.randomUUID() : context.attemptId(),
                    "ACTIVATED", invocation.getArgument(2, Instant.class), Instant.now(),
                    invocation.getArgument(3, Instant.class), true, false,
                    invocation.getArgument(1, UUID.class), invocation.getArgument(4, String.class));
        });
    }

    @Test
    void asyncOpeningReturns201BeforeTheWorkerCallsTheProvider() throws Exception {
        ChallengeVersionEntity current = practicalWithoutTimer();
        UUID challengeId = current.getChallengeId();
        AtomicReference<UUID> reservedAttempt = new AtomicReference<>();
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return new ReservationOutcome(null, List.of());
        }).when(operations).reserve(any());
        when(operations.provisionPracticalAsync(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            UUID attemptId = invocation.getArgument(0, AttemptProvisioningContext.class).attemptId();
            reservedAttempt.set(attemptId);
            AttemptEntity persisted = attempts.findById(attemptId).orElseThrow();
            assertThat(persisted.getReservationConfirmedAt()).isNull();
            assertThat(persisted.getWorkspaceDeadline()).isNotNull();
            return provisioningStatus();
        });
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(challengeId, body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PROVISIONING"))
                .andExpect(jsonPath("$.started_at").value(nullValue()))
                .andExpect(jsonPath("$.expires_at").value(nullValue()));

        assertThat(reservedAttempt.get()).isNull();
        verify(operations, never()).provisionPracticalAsync(any());
        AttemptEntity accepted = attempts.findAll().getFirst();
        assertThat(accepted.getStartedAt()).isNull();
        assertThat(accepted.getProvisioningRequestedAt()).isNull();
        sweep().reconcile();

        AttemptEntity pending = attempts.findById(reservedAttempt.get()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(pending.getStartedAt()).isNull();
        assertThat(pending.getCountsTowardBudget()).isFalse();
        assertThat(pending.getReservationConfirmedAt()).isNull();
        assertThat(pending.getReservationRequestedAt()).isNull();
        assertThat(pending.getProvisioningRequestedAt()).isNotNull();
        assertThat(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE, ChallengeCategory.NORMAL)).isZero();
        verify(operations, never()).reserve(any());
        verify(operations, never()).reserve(any(), any(), any());
        verify(operations).provisionPracticalAsync(any());
        verify(operations, never()).provision(any());
    }

    @Test
    void asyncOpeningWithoutItemsLeavesTheChoiceFrozenUntilActivation() throws Exception {
        ChallengeVersionEntity current = practicalWithoutTimer();
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\",\"use_items\":false}";

        http.perform(studentPost(current.getChallengeId(), body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PROVISIONING"))
                .andExpect(jsonPath("$.reserved_items").isEmpty());

        AttemptEntity pending = attempts.findAll().getFirst();
        assertThat(pending.getItemsDeclined()).isTrue();
        assertThat(pending.getReservationConfirmedAt()).isNull();
        verify(operations, never()).reserve(any());
    }

    @Test
    void theDeclinedChoiceIsAlreadyCommittedWhenTheReservationRuns() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AtomicReference<Boolean> storedWhenReserving = new AtomicReference<>();
        when(operations.reserve(any())).thenAnswer(invocation -> {
            UUID attemptId = invocation.getArgument(0, AttemptProvisioningContext.class).attemptId();
            storedWhenReserving.set(jdbc.queryForObject(
                    "SELECT items_declined FROM attempt WHERE id = ?", Boolean.class, attemptId));
            return new ReservationOutcome(null, List.of());
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());

        openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                new AttemptStartRequest(COURSE, NODE, AttemptType.NORMAL, null, false));
        sweep().reconcile();

        assertThat(storedWhenReserving.get())
                .as("the choice is in the row the reservation reads, not written afterwards")
                .isTrue();
    }

    @Test
    void theSweepHonoursADeclinedChoiceWhenItReservesFirst() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = pendingAttempt(current, null, LocalDateTime.now(), LocalDateTime.now());
        pending.setItemsDeclined(true);
        attempts.saveAndFlush(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());
        AtomicReference<AttemptProvisioningContext> reserved = new AtomicReference<>();
        when(operations.reserve(any())).thenAnswer(invocation -> {
            reserved.set(invocation.getArgument(0, AttemptProvisioningContext.class));
            return new ReservationOutcome(null, List.of());
        });

        sweep().reconcile();

        assertThat(reserved.get()).as("the sweep reserved the pending attempt").isNotNull();
        assertThat(reserved.get().attemptId()).isEqualTo(pending.getId());
        assertThat(reserved.get().itemReservationPolicy().itemsAllowed()).isFalse();
        assertThat(attempts.findById(pending.getId()).orElseThrow().getReservationConfirmedAt()).isNotNull();
    }

    @Test
    void anAsyncOpeningThatKeepsItsItemsAsksForThemAsBefore() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AtomicReference<AttemptProvisioningContext> reserved = new AtomicReference<>();
        UUID shield = UUID.randomUUID();
        when(operations.reserve(any())).thenAnswer(invocation -> {
            reserved.set(invocation.getArgument(0, AttemptProvisioningContext.class));
            return new ReservationOutcome(null, List.of(sampleReservation(shield, "ABSORB_FAILURE")));
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));
        sweep().reconcile();

        assertThat(reserved.get().itemReservationPolicy().itemsAllowed()).isTrue();
        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getItemsDeclined()).isFalse();
        assertThat(stored.getUsedItems()).isEqualTo(shield.toString());
    }

    @Test
    void resumingAPendingAsyncOpeningNeverChangesItsItemChoice() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        var first = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(first.status()).isEqualTo(AttemptStatus.PROVISIONING);

        var again = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                new AttemptStartRequest(COURSE, NODE, AttemptType.NORMAL, null, false));

        assertThat(again.attemptId()).isEqualTo(first.attemptId());
        assertThat(attempts.findById(first.attemptId()).orElseThrow().getItemsDeclined())
                .as("the second request resumes the attempt and cannot flip its choice")
                .isFalse();
        assertThat(attempts.findAll()).hasSize(1);
    }

    @Test
    void continuationKeepsThePinnedLlmAllowedAfterTheCurrentVersionChanges() {
        ChallengeVersionEntity pinned = practicalWithoutTimer();
        pinned.setLlmAllowed(false);
        versions.saveAndFlush(pinned);
        AtomicReference<Boolean> created = new AtomicReference<>();
        when(operations.provisionPracticalAsync(any())).thenAnswer(invocation -> {
            created.set(invocation.getArgument(0, AttemptProvisioningContext.class).llmAllowed());
            return provisioningStatus();
        });

        var pending = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, pinned.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(pending.status()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(created.get()).isFalse();

        ChallengeVersionEntity next = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(pinned.getChallengeId()).versionNumber(2)
                .title("Async practical v2").difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2)
                .approvalThreshold(60).llmAllowed(true).createdBy(STUDENT).createdAt(CREATED_AT).build());
        ChallengeEntity challenge = challenges.findById(pinned.getChallengeId()).orElseThrow();
        challenge.setCurrentVersion(next.getVersionNumber());
        challenges.saveAndFlush(challenge);

        AtomicReference<Boolean> continued = new AtomicReference<>();
        when(operations.practicalProvisioningStatus(any())).thenAnswer(invocation -> {
            continued.set(invocation.getArgument(0, AttemptProvisioningContext.class).llmAllowed());
            return readyStatus();
        });

        sweep().reconcile();

        assertThat(continued.get()).isFalse();
        assertThat(attempts.findById(pending.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void practicalOpeningFreezesEffectiveTutorAcrossChallengeAndCourseCombinations() {
        AtomicReference<Boolean> sent = new AtomicReference<>();
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            sent.set(invocation.getArgument(0, AttemptProvisioningContext.class).llmAllowed());
            return readyStatus();
        }).when(operations).provisionPracticalAsync(any());
        for (boolean challengeLlm : new boolean[] {true, false}) {
            for (boolean courseAi : new boolean[] {true, false}) {
                UUID courseId = UUID.randomUUID();
                ChallengeVersionEntity version = practicalWithoutTimer();
                version.setLlmAllowed(challengeLlm);
                versions.saveAndFlush(version);
                when(courseAiClient.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenAnswer(call -> {
                    assertNoActiveTransaction();
                    return courseAi;
                });

                var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, version.getChallengeId(),
                        request(courseId, NODE, AttemptType.NORMAL));

                boolean expected = challengeLlm && courseAi;
                AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
                assertThat(sent.get()).isEqualTo(expected);
                assertThat(stored.getTutorEnabled()).isEqualTo(expected);
            }
        }
    }

    @Test
    void resendAndSweepRetainFrozenTutorAfterCourseAiChanges() {
        AtomicReference<Boolean> created = new AtomicReference<>();
        doAnswer(invocation -> {
            created.set(invocation.getArgument(0, AttemptProvisioningContext.class).llmAllowed());
            return provisioningStatus();
        }).when(operations).provisionPracticalAsync(any());
        AtomicReference<Boolean> resent = new AtomicReference<>();
        doAnswer(invocation -> {
            resent.set(invocation.getArgument(0, AttemptProvisioningContext.class).llmAllowed());
            return readyStatus();
        }).when(operations).practicalProvisioningStatus(any());
        for (boolean initialCourseAi : new boolean[] {true, false}) {
            UUID courseId = UUID.randomUUID();
            ChallengeVersionEntity version = practicalWithoutTimer();
            version.setLlmAllowed(true);
            versions.saveAndFlush(version);
            when(courseAiClient.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(initialCourseAi);

            var pending = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, version.getChallengeId(),
                    request(courseId, NODE, AttemptType.NORMAL));

            assertThat(created.get()).isEqualTo(initialCourseAi);
            assertThat(attempts.findById(pending.attemptId()).orElseThrow().getTutorEnabled())
                    .isEqualTo(initialCourseAi);

            when(courseAiClient.isAiEnabled(courseId, TestOrganizations.TEST_ORGANIZATION))
                    .thenReturn(!initialCourseAi);

            var resumed = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, version.getChallengeId(),
                    request(courseId, NODE, AttemptType.NORMAL));

            assertThat(resumed.status()).isEqualTo(AttemptStatus.STARTED);
            assertThat(resent.get()).isEqualTo(initialCourseAi);
            assertThat(attempts.findById(pending.attemptId()).orElseThrow().getTutorEnabled())
                    .isEqualTo(initialCourseAi);
        }
    }

    @Test
    void theoreticalAndRecoveryAttemptsLeaveTutorEnabledNull() {
        UUID theoreticalChallengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(theoreticalChallengeId)
                .authorId(STUDENT)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdBy(STUDENT)
                .createdAt(CREATED_AT)
                .build());
        versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(theoreticalChallengeId)
                .versionNumber(1)
                .title("Theoretical")
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(true)
                .retries(2)
                .approvalThreshold(60)
                .llmAllowed(true)
                .createdBy(STUDENT)
                .createdAt(CREATED_AT)
                .build());
        when(operations.theoreticalContentExists(theoreticalChallengeId, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(true);
        ChallengeVersionEntity practicalRecovery = practicalWithoutTimer();
        when(operations.provisionPracticalAsync(any()))
                .thenReturn(readyStatus());

        var theoreticalAttempt = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                theoreticalChallengeId, request(COURSE, NODE, AttemptType.NORMAL));
        var recoveryAttempt = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                practicalRecovery.getChallengeId(), request(COURSE, NODE, AttemptType.LIVES));

        assertThat(attempts.findById(theoreticalAttempt.attemptId()).orElseThrow().getTutorEnabled()).isNull();
        assertThat(attempts.findById(recoveryAttempt.attemptId()).orElseThrow().getTutorEnabled()).isNull();
    }

    @Test
    void readyAsyncOpeningActivatesInTheSameRequest() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        current.setRetries(0);
        versions.saveAndFlush(current);
        String holdId = UUID.randomUUID().toString();
        UUID itemId = UUID.randomUUID();
        when(operations.reserve(any())).thenReturn(
                new ReservationOutcome(holdId, List.of(sampleReservation(itemId, "BOOST_XP"))));
        when(operations.provisionPracticalAsync(any()))
                .thenReturn(readyStatus());

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(response.startedAt()).isNotNull();
        AttemptEntity started = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(started.getCountsTowardBudget()).isTrue();
        assertThat(started.getStartedAt()).isNotNull();
        assertThat(started.getLifeHoldId()).isEqualTo(holdId);
        assertThat(started.getUsedItems()).isEqualTo(itemId.toString());
        assertThat(started.getItemEffects()).isEqualTo("BOOST_XP");
        verify(operations).reserve(any());
    }

    @Test
    void sweepReservesOnlyAfterAuthoritativeReady() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        var pending = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(pending.status()).isEqualTo(AttemptStatus.PROVISIONING);
        sweep().reconcile();
        verify(operations, never()).reserve(any());
        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(readyStatus());

        sweep().reconcile();

        AttemptEntity started = attempts.findById(pending.attemptId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getCountsTowardBudget()).isTrue();
        assertThat(started.getStartedAt()).isNotNull();
        verify(operations, times(1)).reserve(any());
        verify(operations, times(1)).provisionPracticalAsync(any());
        verify(operations, times(2)).practicalProvisioningStatus(any());
    }

    @Test
    void sweepRecoversAnOpeningWithoutAnyRemoteCheckpoints() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = pendingAttempt(current, null, null, LocalDateTime.now());
        pending.setWorkspaceDeadline(null);
        attempts.saveAndFlush(pending);
        when(operations.provisionPracticalAsync(any()))
                .thenReturn(readyStatus());

        sweep().reconcile();

        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getWorkspaceDeadline()).isNotNull();
        assertThat(started.getReservationConfirmedAt()).isNotNull();
        verify(operations, times(1)).reserve(any());
        verify(operations, times(1)).provisionPracticalAsync(any());
        verify(operations, never()).practicalProvisioningStatus(any());
    }

    @Test
    void sweepRetriesCreateWhenProvisioningWasNeverAcknowledged() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, null, null, LocalDateTime.now()));
        when(operations.provisionPracticalAsync(any()))
                .thenReturn(readyStatus());
        PracticalProvisioningSweep sweep = sweep();
        sweep.reconcile();

        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(operations, times(1)).provisionPracticalAsync(any());
        verify(operations, never()).practicalProvisioningStatus(any());
        verify(operations, times(1)).reserve(any());
    }

    @Test
    void remoteFailureCancelsOnceAndReleasesBudgetAndCooldown() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        current.setCooldownMinutes(30);
        versions.saveAndFlush(current);
        when(operations.provisionPracticalAsync(any()))
                .thenReturn(new PracticalWorkspaceStatus(State.FAILED, "REPO_CREATE_FAILED"));

        assertThatThrownBy(() -> openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_WORKSPACE_FAILED");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });

        AttemptEntity cancelled = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.FAILED).orElseThrow();
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getStartedAt()).isNull();
        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(abortedEvents(cancelled.getId())).hasSize(1);
        assertThat(cancelled.getReservationConfirmedAt()).isNull();
        assertThat(cancelled.getReservationRequestedAt()).isNull();
        assertThat(cancelled.getWorkspacePreparationError()).isEqualTo("REPO_CREATE_FAILED");
        assertThat(cancelled.getWorkspacePreparationFailedAt()).isNotNull();
        verify(operations, never()).reserve(any());

        when(operations.provisionPracticalAsync(any()))
                .thenReturn(readyStatus());
        var reopened = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(reopened.attemptId()).isNotEqualTo(cancelled.getId());
        assertThat(reopened.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT, current.getChallengeId(), COURSE,
                ChallengeCategory.NORMAL)).isEqualTo(1);
        assertThat(abortedEvents(cancelled.getId())).hasSize(1);
    }

    @Test
    void refusedBaselineProblemPersistsItsCodeAndHttpStatusOnTheCancelledAttempt() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        PracticalAttemptProblemException problem = baselineNotReadyProblem();
        when(operations.provisionPracticalAsync(any())).thenThrow(problem);

        assertThatThrownBy(() -> openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isSameAs(problem);

        AttemptEntity cancelled = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.FAILED).orElseThrow();
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getWorkspacePreparationError()).isEqualTo("PRACTICAL_BUG_FIX_BASELINE_NOT_READY");
        assertThat(cancelled.getWorkspacePreparationHttpStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(cancelled.getWorkspacePreparationFailedAt()).isNotNull();
    }

    @Test
    void permanentProviderRejectionCancelsInsteadOfRepeatingTheInvalidRequest() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        when(operations.provisionPracticalAsync(any())).thenThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_REJECTED", HttpStatus.BAD_GATEWAY, "invalid provider request"));

        assertThatThrownBy(() -> openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        AttemptEntity cancelled = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.FAILED).orElseThrow();

        sweep().reconcile();

        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getWorkspacePreparationError()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
        assertThat(cancelled.getWorkspacePreparationFailedAt()).isNotNull();
        assertThat(abortedEvents(cancelled.getId())).hasSize(1);
        verify(operations, times(1)).provisionPracticalAsync(any());
    }

    @Test
    void structuredStudentGitProblemCancelsThePendingAsyncAttempt() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        PracticalAttemptProblemException problem = studentGitProblem();
        when(operations.provisionPracticalAsync(any())).thenThrow(problem);

        assertThatThrownBy(() -> openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isSameAs(problem);

        AttemptEntity cancelled = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.FAILED).orElseThrow();
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(abortedEvents(cancelled.getId())).hasSize(1);
        assertThat(abortedEvents(cancelled.getId()).getFirst().getPayload())
                .contains("\"closure_detail\":\"PRACTICAL_PROVISIONING_FAILED: PRACTICAL_STUDENT_GIT_NOT_CONFIGURED\"");
        verify(operations, times(1)).provisionPracticalAsync(any());
    }

    @Test
    void terminalCreateRejectionClosesOnceWithDurableMissingRowAbortFence() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        PracticalAttemptProblemException problem = studentGitProblem();
        when(operations.provisionPracticalAsync(any())).thenThrow(problem);
        doAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0, AttemptProvisioningContext.class);
            UUID abortKey = invocation.getArgument(1, UUID.class);
            return new PracticalAttemptAbortResponse(context.attemptId(), "ABORTED", abortKey, Instant.now(),
                    false, "PROVIDER_TERMINAL_FAILURE", 0, 0, "NOT_REQUIRED", true, null);
        }).when(operations).abortPractical(any(), any(), any(), any());

        assertThatThrownBy(() -> openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL))).isSameAs(problem);

        AttemptEntity closed = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION, STUDENT, current.getChallengeId(), COURSE,
                AttemptStatus.FAILED).orElseThrow();
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getCountsTowardBudget()).isFalse();
        assertThat(closed.getStartedAt()).isNull();
        assertThat(closed.getPracticalAbortRequestedAt()).isNotNull();
        assertThat(closed.getPracticalAbortConfirmedAt()).isNotNull();
        assertThat(closed.getReservationRequestedAt()).isNull();
        assertThat(closed.getReservationConfirmedAt()).isNull();
        assertThat(closed.getLifeHoldId()).isNull();
        assertThat(abortedEvents(closed.getId())).hasSize(1);
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                closed.getStatus(), closed.getCountsTowardBudget(), closed.getCategory(), closed.getClosureReason(),
                new AttemptProvisioningPhase.CompensationSignals(
                        Boolean.TRUE.equals(closed.getStaffAnnulled()), false, false, false))))
                .isEqualTo(AttemptProvisioningPhase.COMPENSATION_NOT_REQUIRED);
        verify(operations, times(1)).abortPractical(any(), any(), any(), any());
        verify(operations, never()).reserve(any());
        verify(operations, never()).releasePractical(any(), anyInt(), any());

        sweep().reconcile();

        assertThat(attempts.findById(closed.getId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(abortedEvents(closed.getId())).hasSize(1);
        verify(operations, times(1)).abortPractical(any(), any(), any(), any());
        verify(operations, times(1)).provisionPracticalAsync(any());
    }

    @Test
    void terminalCreateRejectionWithPlainNotFoundAbortStaysPendingUntilTheFenceAck() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        PracticalAttemptProblemException problem = studentGitProblem();
        when(operations.provisionPracticalAsync(any())).thenThrow(problem);
        when(operations.abortPractical(any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ABORT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE, "the missing row is not fenced yet"));

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);

        AttemptEntity pending = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION, STUDENT, current.getChallengeId(), COURSE,
                AttemptStatus.PROVISIONING).orElseThrow();
        assertThat(pending.getPracticalAbortRequestedAt()).isNotNull();
        assertThat(pending.getPracticalAbortConfirmedAt()).isNull();
        assertThat(abortedEvents(pending.getId())).isEmpty();

        doAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0, AttemptProvisioningContext.class);
            UUID abortKey = invocation.getArgument(1, UUID.class);
            return new PracticalAttemptAbortResponse(context.attemptId(), "ABORTED", abortKey, Instant.now(),
                    false, "PROVIDER_TERMINAL_FAILURE", 0, 0, "NOT_REQUIRED", true, null);
        }).when(operations).abortPractical(any(), any(), any(), any());
        sweep().reconcile();

        AttemptEntity closed = attempts.findById(pending.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getPracticalAbortConfirmedAt()).isNotNull();
        assertThat(abortedEvents(closed.getId())).hasSize(1);
        verify(operations, times(2)).abortPractical(any(), any(), any(), any());
    }

    @Test
    void structuredDependencyProblemKeepsTheAsyncAttemptRetryable() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        PracticalAttemptProblemException problem = identityProblem();
        when(operations.provisionPracticalAsync(any())).thenThrow(problem);

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);

        AttemptEntity pending = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(abortedEvents(pending.getId())).isEmpty();
        verify(operations, times(1)).provisionPracticalAsync(any());
    }

    @Test
    void structuredWorkspaceProvisioningProblemKeepsTheAsyncAttemptRetryableAndRecoversReady() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        PracticalAttemptProblemException problem = workspaceProvisioningProblem();
        when(operations.provisionPracticalAsync(any())).thenThrow(problem);

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);

        AttemptEntity pending = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(abortedEvents(pending.getId())).isEmpty();

        doReturn(readyStatus())
                .when(operations).provisionPracticalAsync(any());
        sweep().reconcile();

        assertThat(attempts.findById(pending.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.STARTED);
        verify(operations, times(2)).provisionPracticalAsync(any());
    }

    @Test
    void permanentWorkspaceNotConfigured503CancelsTheAsyncAttemptWithTheUpstreamCause() {
        assertPermanent503CancelsWithCause("PRACTICAL_WORKSPACE_NOT_CONFIGURED", "workspace-not-configured");
    }

    @Test
    void permanentCredentialRejected503CancelsTheAsyncAttemptWithTheUpstreamCause() {
        assertPermanent503CancelsWithCause("PRACTICAL_GIT_CREDENTIAL_REJECTED", "provider-credential-rejected");
    }

    private void assertPermanent503CancelsWithCause(String code, String typeSlug) {
        ChallengeVersionEntity current = practicalWithoutTimer();
        when(operations.provisionPracticalAsync(any())).thenThrow(permanent503Problem(code, typeSlug));

        assertThatThrownBy(() -> openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));

        AttemptEntity cancelled = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.FAILED).orElseThrow();
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(abortedEvents(cancelled.getId())).hasSize(1);
        assertThat(abortedEvents(cancelled.getId()).getFirst().getPayload())
                .contains("\"closure_detail\":\"PRACTICAL_PROVISIONING_FAILED: " + code + "\"");
    }

    @Test
    void timeoutCancelsPendingAsyncAttemptExactlyOnce() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, LocalDateTime.now().minusMinutes(10), LocalDateTime.now().minusMinutes(10),
                LocalDateTime.now().minusMinutes(10)));

        PracticalProvisioningSweep sweep = sweep();
        sweep.reconcile();
        sweep.reconcile();

        AttemptEntity cancelled = attempts.findById(pending.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getStartedAt()).isNull();
        assertThat(abortedEvents(pending.getId())).hasSize(1);
        verify(operations, times(1)).practicalProvisioningStatus(any());
    }

    @Test
    void unknownHttpFailureKeepsTheRowUntilTheWorkerSucceeds() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        when(operations.provisionPracticalAsync(any()))
                .thenThrow(new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE, "workspace outcome unknown"));

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);

        AttemptEntity pending = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(pending.getReservationConfirmedAt()).isNull();
        verify(operations, never()).reserve(any());
        assertThat(pending.getProvisioningRequestedAt()).isNull();
        assertThat(pending.getStartedAt()).isNull();
        Instant persistedDeadline = pending.getWorkspaceDeadline();
        assertThat(persistedDeadline).isNotNull();
        assertThat(abortedEvents(pending.getId())).isEmpty();

        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "still unknown"))
                .when(operations).provisionPracticalAsync(any());
        sweep().reconcile();
        assertThat(attempts.findById(pending.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.PROVISIONING);

        doReturn(readyStatus())
                .when(operations).provisionPracticalAsync(any());
        sweep().reconcile();

        assertThat(attempts.findById(pending.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.STARTED);
        verify(operations, times(1)).reserve(any());
        ArgumentCaptor<AttemptProvisioningContext> contexts =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(3)).provisionPracticalAsync(contexts.capture());
        assertThat(contexts.getAllValues()).extracting(AttemptProvisioningContext::deadline)
                .containsOnly(persistedDeadline);
    }

    @Test
    void uncertainReservationIsRetriedAtActivationWithTheSameIdentity() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());
        when(operations.reserve(any())).thenThrow(new AccountingReservationException(
                "ACCOUNTING_RESERVATION_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "outcome unknown"));

        var pendingResponse = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));
        AttemptEntity pending = attempts.findById(pendingResponse.attemptId()).orElseThrow();

        sweep().reconcile();

        AttemptEntity uncertain = attempts.findById(pending.getId()).orElseThrow();
        assertThat(uncertain.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(uncertain.getReservationRequestedAt()).isNotNull();
        assertThat(uncertain.getReservationConfirmedAt()).isNull();
        assertThat(uncertain.getStartedAt()).isNull();
        assertThat(abortedEvents(pending.getId())).isEmpty();
        doReturn(new ReservationOutcome(null, List.of())).when(operations).reserve(any());

        sweep().reconcile();
        sweep().reconcile();

        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getReservationConfirmedAt()).isNotNull();
        assertThat(started.getReservationGeneration()).isNull();
        verify(operations, never()).reserve(any(), any(), any());
        verify(operations, never()).releasePractical(any(), anyInt(), any());
        ArgumentCaptor<AttemptProvisioningContext> contexts =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(2)).reserve(contexts.capture());
        assertThat(contexts.getAllValues()).containsOnly(contexts.getValue());
        assertThat(contexts.getValue().attemptId()).isEqualTo(pending.getId());
    }

    @Test
    void rejectedReservationCancelsAfterTheWorkspaceIsReady() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());
        when(operations.reserve(any())).thenThrow(
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null));

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));
        sweep().reconcile();

        AttemptEntity cancelled = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getStartedAt()).isNull();
        assertThat(cancelled.getReservationConfirmedAt()).isNull();
        assertThat(cancelled.getReservationRequestedAt()).isNull();
        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(abortedEvents(cancelled.getId())).hasSize(1);
        verify(operations, times(1)).reserve(any());
        verify(operations, times(1)).provisionPracticalAsync(any());
    }

    @Test
    void delayedReservationResponseCannotRestoreAReleasedRoundOrActivate() throws Exception {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, null, LocalDateTime.now(), LocalDateTime.now()));
        pending.setReservationGeneration(1);
        attempts.saveAndFlush(pending);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        UUID itemId = UUID.randomUUID();
        String holdId = UUID.randomUUID().toString();
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());
        when(operations.reserve(any(), any(), any())).thenAnswer(invocation -> {
            entered.countDown();
            assertThat(answer.await(10, TimeUnit.SECONDS)).isTrue();
            return new ReservationOutcome(holdId, List.of(sampleReservation(itemId, "BOOST_XP")));
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            var opening = executor.submit(() -> continuation.reconcile(pending.getId()));
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                AttemptEntity releasing = checkpoints.beginRelease(pending.getId(), UUID.randomUUID());
                assertThat(releasing.getReleaseRequestedAt()).isNotNull();
                assertThat(checkpoints.confirmRelease(pending.getId(), releasing.getReservationGeneration(), releasing.getReleaseKey()).getReleaseConfirmedAt()).isNotNull();
            } finally {
                answer.countDown();
            }
            opening.get(20, TimeUnit.SECONDS);
        }

        AttemptEntity stored = attempts.findById(pending.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(stored.getReleaseConfirmedAt()).isNotNull();
        assertThat(stored.getReservationConfirmedAt()).isNull();
        assertThat(stored.getLifeHoldId()).isNull();
        assertThat(stored.getUsedItems()).isNull();
        assertThat(stored.getActivationKey()).isNull();
        verify(operations, never()).activatePractical(any(), any(), any(), any(), any());
    }

    @Test
    void activationIntentPreventsConcurrentRelease() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = pendingAttempt(current, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now());
        pending.setReservationGeneration(1);
        pending.setReservationRequestedAt(LocalDateTime.now());
        attempts.saveAndFlush(pending);
        UUID activationKey = UUID.randomUUID();

        checkpoints.saveActivationIntent(pending.getId(), activationKey, LocalDateTime.now(), null);
        AttemptEntity afterRelease = checkpoints.beginRelease(pending.getId(), UUID.randomUUID());

        assertThat(afterRelease.getActivationKey()).isEqualTo(activationKey);
        assertThat(afterRelease.getReleaseRequestedAt()).isNull();
        assertThat(afterRelease.getReleaseKey()).isNull();
        assertThat(attempts.findById(pending.getId()).orElseThrow().getReleaseRequestedAt()).isNull();
    }

    @Test
    void cancellationDuringReservationIsDeferredUntilTheSnapshotIsSaved() throws Exception {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, null, LocalDateTime.now(), LocalDateTime.now()));
        UUID itemId = UUID.randomUUID();
        String holdId = UUID.randomUUID().toString();
        CountDownLatch reservationEntered = new CountDownLatch(1);
        CountDownLatch finishReservation = new CountDownLatch(1);
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());
        when(operations.reserve(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            reservationEntered.countDown();
            assertThat(finishReservation.await(10, TimeUnit.SECONDS)).isTrue();
            return new ReservationOutcome(holdId, List.of(sampleReservation(itemId, "BOOST_XP")));
        });
        when(operations.activatePractical(any(), any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_DEADLINE_PASSED",
                        HttpStatus.CONFLICT, "deadline passed", null, true));

        try (var executor = Executors.newFixedThreadPool(2)) {
            var opening = executor.submit(() -> continuation.reconcile(pending.getId()));
            assertThat(reservationEntered.await(10, TimeUnit.SECONDS)).isTrue();
            var deferred = executor.submit(() -> closure.closeProvisioningAsCancelled(
                    pending.getId(), "cancel during reservation"));
            assertThat(deferred.get(20, TimeUnit.SECONDS))
                    .as("the closure waits for the reservation snapshot")
                    .isFalse();
            finishReservation.countDown();
            opening.get(20, TimeUnit.SECONDS);
        }

        AttemptEntity cancelled = attempts.findById(pending.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(cancelled.getStartedAt()).isNull();
        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(cancelled.getLifeHoldId()).isEqualTo(holdId);
        assertThat(cancelled.getUsedItems()).isEqualTo(itemId.toString());
        assertThat(abortedEvents(pending.getId())).hasSize(1);
        assertThat(abortedEvents(pending.getId()).getFirst().getPayload())
                .contains(itemId.toString());
    }

    @Test
    void positiveTimerPracticalAttemptOpensAsynchronously() {
        ChallengeVersionEntity current = practicalWithTimer(25);
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());

        var pendingResponse = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(pendingResponse.status()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(pendingResponse.startedAt()).isNull();
        assertThat(pendingResponse.expiresAt()).isNull();
        AttemptEntity pending = attempts.findById(pendingResponse.attemptId()).orElseThrow();
        assertThat(pending.getCountsTowardBudget()).isFalse();

        sweep().reconcile();

        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getCountsTowardBudget()).isTrue();
        assertThat(started.getStartedAt()).isNotNull();
        assertThat(started.getExpiresAt()).isAfter(started.getStartedAt());
        verify(operations, never()).provision(any());
    }

    @Test
    void dueDateOnlyAsyncAttemptPublishesTheDeadlineOnlyAtActivation() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        LocalDateTime dueDate = LocalDateTime.now().plusDays(8).withNano(0);
        current.setDueDate(dueDate);
        versions.saveAndFlush(current);
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());

        var response = openAndContinue(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.status()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(response.expiresAt()).isNull();
        AttemptEntity pending = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(pending.getExpiresAt()).isNull();
        assertThat(pending.getWorkspaceDeadline()).isNotNull();

        sweep().reconcile();

        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getExpiresAt()).isEqualTo(dueDate);
    }

    @Test
    void flagOffSweepStillDrainsPersistedAsyncRows() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now()));
        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(readyStatus());

        AsyncProvisioningProperties disabled = new AsyncProvisioningProperties(
                false, AsyncProvisioningProperties.DEFAULT_INTERVAL_MS,
                AsyncProvisioningProperties.DEFAULT_INITIAL_DELAY_MS,
                AsyncProvisioningProperties.DEFAULT_TIMEOUT, AsyncProvisioningProperties.DEFAULT_BATCH_SIZE);
        new PracticalProvisioningSweep(attempts, continuation, disabled).reconcile();

        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getCountsTowardBudget()).isTrue();
    }

    @Test
    void activationRacingWithCancellationClosesTheAttemptOnce() throws Exception {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now()));
        CyclicBarrier barrier = new CyclicBarrier(2);
        when(operations.practicalProvisioningStatus(any())).thenAnswer(invocation -> {
            barrier.await(10, TimeUnit.SECONDS);
            return readyStatus();
        });
        when(operations.activatePractical(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse(
                        invocation.getArgument(0, AttemptProvisioningContext.class).attemptId(),
                        "ACTIVATED", invocation.getArgument(2, Instant.class), Instant.now(),
                        invocation.getArgument(3, Instant.class), true, false,
                        invocation.getArgument(1, UUID.class), invocation.getArgument(4, String.class)));
        AtomicReference<RuntimeException> activationFailure = new AtomicReference<>();
        AtomicReference<Boolean> cancelled = new AtomicReference<>();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var activation = executor.submit(() -> {
                try {
                    continuation.reconcile(pending.getId());
                } catch (RuntimeException failure) {
                    activationFailure.set(failure);
                }
            });
            var cancellation = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return closure.closeProvisioningAsCancelled(pending.getId(), "race");
            });
            activation.get(20, TimeUnit.SECONDS);
            cancelled.set(cancellation.get(20, TimeUnit.SECONDS));
        }
        if (activationFailure.get() != null) {
            assertThat(activationFailure.get()).isInstanceOfSatisfying(
                    PracticalAttemptProvisioningException.class,
                    exception -> assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_STATE_CONFLICT"));
        }

        AttemptEntity finalState = attempts.findById(pending.getId()).orElseThrow();
        List<OutboxEventEntity> aborted = abortedEvents(pending.getId());
        if (finalState.getStatus() == AttemptStatus.STARTED) {
            assertThat(cancelled.get()).isFalse();
            assertThat(finalState.getStartedAt()).isNotNull();
            assertThat(finalState.getCountsTowardBudget()).isTrue();
            assertThat(aborted).isEmpty();
        } else if (finalState.getStatus() == AttemptStatus.FAILED) {
            assertThat(finalState.getClosureReason()).isEqualTo("CANCELLED");
            assertThat(finalState.getStartedAt()).isNull();
            assertThat(cancelled.get()).isTrue();
            assertThat(aborted).hasSize(1);
        } else {
            assertThat(finalState.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
            assertThat(cancelled.get()).as("the closure waits for the reservation snapshot").isFalse();
            assertThat(aborted).isEmpty();
        }
    }

    @Test
    void abortRequestedBeforeRemoteAbortNeverClosesAnAlreadyActivatedAttempt() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        UUID key = UUID.randomUUID();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now()));
        pending.setActivationKey(key);
        pending.setActivationStartedAt(LocalDateTime.now().minusMinutes(1));
        pending.setActivationDeadline(LocalDateTime.now().plusMinutes(30));
        pending.setPracticalAbortRequestedAt(LocalDateTime.now().minusSeconds(30));
        pending.setPracticalAbortReason("PREPARATION_TIMEOUT");
        attempts.saveAndFlush(pending);
        when(operations.abortPractical(any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ALREADY_ACTIVATED",
                        HttpStatus.CONFLICT, "already active", null, false));
        when(operations.practicalProvisioningStatus(any())).thenReturn(activatedStatus(key));

        sweep().reconcile();

        AttemptEntity active = attempts.findById(pending.getId()).orElseThrow();
        assertThat(active.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(active.getStartedAt()).isNotNull();
        assertThat(abortedEvents(pending.getId())).isEmpty();
    }

    @Test
    void transientAbortFailureKeepsThePendingRowAndRetriesDurably() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, null, LocalDateTime.now(), LocalDateTime.now()));
        pending.setPracticalAbortRequestedAt(LocalDateTime.now().minusSeconds(30));
        pending.setPracticalAbortReason("PREPARATION_TIMEOUT");
        attempts.saveAndFlush(pending);
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ABORT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "unknown")).when(operations)
                .abortPractical(any(), any(), any(), any());

        sweep().reconcile();

        AttemptEntity stillPending = attempts.findById(pending.getId()).orElseThrow();
        assertThat(stillPending.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(stillPending.getPracticalAbortConfirmedAt()).isNull();
        assertThat(abortedEvents(pending.getId())).isEmpty();

        doReturn(new ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse(
                pending.getId(), "ABORTED", UUID.randomUUID(), Instant.now(), false,
                "PREPARATION_TIMEOUT", 1, 1, "NOT_REQUIRED", true, null))
                .when(operations).abortPractical(any(), any(), any(), any());
        sweep().reconcile();

        AttemptEntity closed = attempts.findById(pending.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getPracticalAbortConfirmedAt()).isNotNull();
        assertThat(abortedEvents(pending.getId())).hasSize(1);
    }

    @Test
    void peerDesktopWaitAbortIsFinalizedLocallyWithoutEchoingTheAbort() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, null, LocalDateTime.now(), LocalDateTime.now()));
        pending.setWorkspaceReadyAt(LocalDateTime.now());
        attempts.saveAndFlush(pending);
        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(peerAbortedStatus("DESKTOP_WAIT_LIFETIME_EXPIRED"));
        // Tema 05 refuses its own reason on the abort command; Motor must never send it.
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ABORT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "reason must be one of [...]")).when(operations)
                .abortPractical(any(), any(), any(), any());

        sweep().reconcile();
        sweep().reconcile();

        AttemptEntity closed = attempts.findById(pending.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getCountsTowardBudget()).isFalse();
        assertThat(closed.getStartedAt()).isNull();
        assertThat(closed.getPracticalAbortReason()).isEqualTo("DESKTOP_WAIT_LIFETIME_EXPIRED");
        assertThat(closed.getPracticalAbortConfirmedAt()).isNotNull();
        assertThat(abortedEvents(pending.getId())).hasSize(1);
        verify(operations, never()).abortPractical(any(), any(), any(), any());
        verify(operations, never()).reserve(any());
    }

    @Test
    void unconfirmedAbortOfAPeerAbortedAttemptStopsRetryingAndCloses() {
        // The state left by the retry loop: Motor echoed the peer's own reason, Tema 05 answered
        // 400 and the abort stayed unconfirmed while the attempt kept PROVISIONING.
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, null, LocalDateTime.now(), LocalDateTime.now()));
        pending.setWorkspaceReadyAt(LocalDateTime.now());
        pending.setPracticalAbortRequestedAt(LocalDateTime.now().minusHours(6));
        pending.setPracticalAbortReason("DESKTOP_WAIT_LIFETIME_EXPIRED");
        attempts.saveAndFlush(pending);
        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(peerAbortedStatus("DESKTOP_WAIT_LIFETIME_EXPIRED"));

        sweep().reconcile();
        sweep().reconcile();
        sweep().reconcile();

        AttemptEntity closed = attempts.findById(pending.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getPracticalAbortConfirmedAt()).isNotNull();
        assertThat(abortedEvents(pending.getId())).hasSize(1);
        // Practical owns that reason: the abort is confirmed locally and never asked for.
        verify(operations, never()).abortPractical(any(), any(), any(), any());
    }

    @Test
    void deadlineAbortRecoversTheOriginalReservationBeforeClosing() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, null, LocalDateTime.now(), LocalDateTime.now().minusMinutes(5)));
        pending.setWorkspaceReadyAt(LocalDateTime.now().minusMinutes(4));
        pending.setReservationRequestedAt(LocalDateTime.now().minusMinutes(1));
        pending.setWorkspaceDeadline(Instant.now().minusSeconds(1));
        attempts.saveAndFlush(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus());
        String holdId = UUID.randomUUID().toString();
        UUID itemId = UUID.randomUUID();
        when(operations.reserve(any())).thenThrow(new AccountingReservationException(
                "ACCOUNTING_RESERVATION_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "outcome unknown"))
                .thenReturn(new ReservationOutcome(holdId, List.of(sampleReservation(itemId, "BOOST_XP"))));

        sweep().reconcile();

        AttemptEntity deferred = attempts.findById(pending.getId()).orElseThrow();
        assertThat(deferred.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(deferred.getPracticalAbortConfirmedAt()).isNotNull();
        assertThat(abortedEvents(pending.getId())).isEmpty();

        sweep().reconcile();

        AttemptEntity closed = attempts.findById(pending.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getLifeHoldId()).isEqualTo(holdId);
        assertThat(abortedEvents(pending.getId())).singleElement().satisfies(event ->
                assertThat(event.getPayload()).contains(pending.getId().toString(), itemId.toString()));
        verify(operations, times(2)).reserve(argThat(context -> context.attemptId().equals(pending.getId())));
        verify(operations, never()).releasePractical(any(), anyInt(), any());
        verify(operations, never()).abortPractical(any(), any(), any(), any());
    }

    @Test
    void ambiguousReservationIsReleasedBeforeDurableClosureAndSurvivesRestart() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity attemptA = attempts.saveAndFlush(pendingAttempt(
                current, null, LocalDateTime.now(CLOCK).minusMinutes(2), LocalDateTime.now(CLOCK).minusMinutes(5)));
        attemptA.setReservationGeneration(1);
        attemptA.setWorkspaceReadyAt(LocalDateTime.now(CLOCK).minusMinutes(4));
        attemptA = attempts.saveAndFlush(attemptA);

        ChallengeVersionEntity other = practicalWithoutTimer();
        AttemptEntity attemptB = attempts.saveAndFlush(pendingAttempt(
                other, LocalDateTime.now(CLOCK).minusMinutes(1), LocalDateTime.now(CLOCK).minusMinutes(2),
                LocalDateTime.now(CLOCK).minusMinutes(5)));
        attemptB.setWorkspaceReadyAt(LocalDateTime.now(CLOCK).minusMinutes(4));
        attemptB.setReservationGeneration(2);
        attempts.saveAndFlush(attemptB);

        UUID attemptAId = attemptA.getId();
        UUID attemptBId = attemptB.getId();
        when(operations.practicalProvisioningStatus(any())).thenAnswer(invocation -> {
            UUID attemptId = invocation.getArgument(0, AttemptProvisioningContext.class).attemptId();
            return attemptId.equals(attemptAId) ? readyStatus() : readyWaitingDesktop();
        });
        doThrow(new AccountingReservationException("ACCOUNTING_RESERVATION_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "the reservation answer was lost"))
                .when(operations).reserve(any(), any(), any());

        sweep().reconcile();

        AttemptEntity ambiguous = attempts.findById(attemptAId).orElseThrow();
        assertThat(ambiguous.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(ambiguous.getReservationRequestedAt()).isNotNull();
        assertThat(ambiguous.getReservationConfirmedAt()).isNull();
        assertThat(ambiguous.getReservationGeneration()).isEqualTo(1);

        ambiguous.setWorkspaceDeadline(CLOCK.instant().minusSeconds(1));
        attempts.saveAndFlush(ambiguous);

        sweep().reconcile();

        AttemptEntity closed = attempts.findById(attemptAId).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getReservationRequestedAt()).isNull();
        assertThat(closed.getReservationConfirmedAt()).isNull();
        assertThat(closed.getReleaseConfirmedAt()).isNotNull();
        assertThat(closed.getLifeHoldId()).isNull();
        assertThat(abortedEvents(attemptAId)).hasSize(1);

        ArgumentCaptor<AttemptProvisioningContext> released =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        ArgumentCaptor<Integer> generation = ArgumentCaptor.forClass(Integer.class);
        verify(operations, times(1)).releasePractical(released.capture(), generation.capture(), any());
        assertThat(released.getValue().attemptId()).isEqualTo(attemptAId);
        assertThat(generation.getValue()).isEqualTo(1);

        AttemptEntity untouched = attempts.findById(attemptBId).orElseThrow();
        assertThat(untouched.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(untouched.getReservationGeneration()).isEqualTo(2);
        assertThat(untouched.getReservationConfirmedAt()).isNotNull();
        assertThat(untouched.getReleaseConfirmedAt()).isNull();

        sweep().reconcile();

        verify(operations, times(1)).releasePractical(any(), anyInt(), any());
        assertThat(abortedEvents(attemptAId)).hasSize(1);
    }

    @Test
    void rejectedActivationIntentDoesNotChargeTheWaitBeforeReconnect() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now().minusMinutes(5)));
        pending.setWorkspaceReadyAt(LocalDateTime.now().minusMinutes(4));
        attempts.saveAndFlush(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus(true));
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_PENDING",
                HttpStatus.SERVICE_UNAVAILABLE, "desktop went away"))
                .when(operations).activatePractical(any(), any(), any(), any(), any());

        sweep().reconcile();
        AttemptEntity rejected = attempts.findById(pending.getId()).orElseThrow();
        assertThat(rejected.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(rejected.getActivationKey()).isNull();
        assertThat(rejected.getActivationStartedAt()).isNull();
        assertThat(rejected.getReservationConfirmedAt()).isNotNull();

        CLOCK.advance(Duration.ofMinutes(5));
        doAnswer(invocation -> new ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse(
                invocation.getArgument(0, AttemptProvisioningContext.class).attemptId(),
                "ACTIVATED", invocation.getArgument(2, Instant.class), CLOCK.instant(),
                invocation.getArgument(3, Instant.class), true, false,
                invocation.getArgument(1, UUID.class), invocation.getArgument(4, String.class)))
                .when(operations).activatePractical(any(), any(), any(), any(), any());

        sweep().reconcile();
        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getStartedAt()).isNotNull();
        assertThat(started.getStartedAt()).isAfter(LocalDateTime.now().minusMinutes(1));
        verify(operations, never()).reserve(any());
        verify(operations, never()).releasePractical(any(), anyInt(), any());
        verify(operations, times(2)).activatePractical(any(), any(), any(), any(), any());
    }

    @Test
    void explicitNoApplyReleasesTheRoundAndReconnectAdvancesTheGeneration() {
        ChallengeVersionEntity current = practicalWithoutTimer();
        AttemptEntity pending = attempts.saveAndFlush(pendingAttempt(
                current, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now().minusMinutes(5)));
        pending.setWorkspaceReadyAt(LocalDateTime.now().minusMinutes(4));
        pending.setReservationGeneration(1);
        attempts.saveAndFlush(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(readyStatus(true));
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_PENDING",
                HttpStatus.SERVICE_UNAVAILABLE, "desktop went away"))
                .when(operations).activatePractical(any(), any(), any(), any(), any());

        sweep().reconcile();

        AttemptEntity released = attempts.findById(pending.getId()).orElseThrow();
        assertThat(released.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(released.getReleaseConfirmedAt()).isNotNull();
        assertThat(released.getReservationConfirmedAt()).isNull();
        assertThat(released.getReservationRequestedAt()).isNull();
        assertThat(released.getReservationGeneration()).isEqualTo(1);
        verify(operations).releasePractical(any(), eq(1), any());

        doAnswer(invocation -> new ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse(
                invocation.getArgument(0, AttemptProvisioningContext.class).attemptId(),
                "ACTIVATED", invocation.getArgument(2, Instant.class), CLOCK.instant(),
                invocation.getArgument(3, Instant.class), true, false,
                invocation.getArgument(1, UUID.class), invocation.getArgument(4, String.class)))
                .when(operations).activatePractical(any(), any(), any(), any(), any());

        sweep().reconcile();

        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(operations).reserve(any(), any(), eq(2));
    }

    private static final class MutableClock extends Clock {
        private volatile Instant instant;

        private MutableClock(Instant initial) {
            instant = initial;
        }

        private void set(Instant value) {
            instant = value;
        }

        private void advance(Duration amount) {
            instant = instant.plus(amount);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.systemDefault();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private static PracticalWorkspaceStatus activatedStatus(UUID key) {
        return new PracticalWorkspaceStatus(State.READY, null, true, true, false, null, null,
                Instant.now(), null, null, Instant.now(), Instant.now().plusSeconds(1800), key,
                null, null, "ACTIVE", "NOT_REQUIRED", null);
    }

    /** Runs one durable continuation after acceptance, then reads the current response. */
    private AttemptResponse openAndContinue(
            UUID studentId, UUID organizationId, UUID challengeId,
            AttemptStartRequest request) {
        var accepted = service.start(studentId, organizationId, challengeId, request);
        AttemptEntity saved = attempts.findById(accepted.attemptId()).orElseThrow();
        if (saved.getStatus() == AttemptStatus.PROVISIONING
                && Boolean.FALSE.equals(saved.getCountsTowardBudget())) {
            AttemptEntity current;
            try {
                current = continuation.reconcile(saved.getId());
            } catch (PracticalAttemptProvisioningException failure) {
                if (failure.getStatus() == HttpStatus.BAD_GATEWAY || failure.closesProvisioning()) {
                    throw failure;
                }
                return service.start(studentId, organizationId, challengeId, request);
            } catch (AccountingReservationException failure) {
                return service.start(studentId, organizationId, challengeId, request);
            }
            if (current.getStatus() == AttemptStatus.FAILED) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_WORKSPACE_FAILED",
                        HttpStatus.SERVICE_UNAVAILABLE, "The workspace could not be prepared", null, true);
            }
            return service.start(studentId, organizationId, challengeId, request);
        }
        return accepted;
    }

    private PracticalProvisioningSweep sweep() {
        return new PracticalProvisioningSweep(attempts, continuation, asyncProperties);
    }

    private static PracticalWorkspaceStatus provisioningStatus() {
        return new PracticalWorkspaceStatus(State.PROVISIONING, null);
    }

    private static PracticalWorkspaceStatus readyStatus() {
        return readyStatus(false);
    }

    private static PracticalWorkspaceStatus readyStatus(boolean desktopRequired) {
        return new PracticalWorkspaceStatus(State.READY, null, true, true, desktopRequired,
                desktopRequired ? Boolean.TRUE : null, desktopRequired ? "session-1" : null,
                Instant.now(), null, null, null, null, null, null, null, "PENDING", "NOT_REQUIRED", null);
    }

    private static PracticalWorkspaceStatus readyWaitingDesktop() {
        return new PracticalWorkspaceStatus(State.READY, null, true, true, true, false, "session-1",
                Instant.now(), null, null, null, null, null, null, null, "PENDING", "NOT_REQUIRED", null);
    }

    private static PracticalWorkspaceStatus peerAbortedStatus(String reason) {
        return new PracticalWorkspaceStatus(State.FAILED, "PRACTICAL_TECHNICAL_ABORT", true, true, true, false,
                null, Instant.now(), null, null, null, null, null, Instant.now(), reason, "ABORTED",
                "PENDING", null);
    }

    private static PracticalWorkspaceStatus failedStatus(String code) {
        return new PracticalWorkspaceStatus(State.FAILED, code);
    }

    private AttemptEntity pendingAttempt(ChallengeVersionEntity version, LocalDateTime reservationConfirmedAt,
            LocalDateTime provisioningRequestedAt, LocalDateTime createdAt) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(STUDENT)
                .challengeId(version.getChallengeId())
                .challengeVersionId(version.getId())
                .courseId(COURSE)
                .nodeId(NODE)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(2)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(Boolean.FALSE)
                .reservationConfirmedAt(reservationConfirmedAt)
                .provisioningRequestedAt(provisioningRequestedAt)
                .workspaceDeadline(Instant.now().plus(Duration.ofDays(7)))
                .startedAt(null)
                .createdBy(STUDENT)
                .createdAt(createdAt)
                .build();
    }

    private List<OutboxEventEntity> abortedEvents(UUID attemptId) {
        return outboxEvents.findByAggregateId(attemptId).stream()
                .filter(event -> ChallengeEventTypes.CHALLENGE_ABORTED.equals(event.getEventType()))
                .toList();
    }

    private ChallengeVersionEntity practicalWithoutTimer() {
        ChallengeVersionEntity current = practical(CREATED_AT.minusDays(1));
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        return current;
    }

    private ChallengeVersionEntity practicalWithTimer(int timeLimitMinutes) {
        ChallengeVersionEntity current = practical(CREATED_AT.minusDays(1));
        current.setTimeLimitMinutes(timeLimitMinutes);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        return current;
    }

    private ChallengeVersionEntity practical(LocalDateTime createdAt) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(STUDENT)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(STUDENT).createdAt(createdAt).build());
        return versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title("Async practical")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2)
                .approvalThreshold(60).createdBy(STUDENT).createdAt(createdAt).build());
    }

    private AttemptStartRequest request(UUID courseId, UUID nodeId, AttemptType type) {
        return new AttemptStartRequest(courseId, nodeId, type);
    }

    private MockHttpServletRequestBuilder studentPost(UUID challengeId, String body) {
        return post(OPEN_ROUTE.formatted(challengeId)).contentType(MediaType.APPLICATION_JSON).content(body)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private CourseParameters rewardParameters() {
        return new CourseParameters(Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30), 15, 20, 3, Map.of("mandatory", 100, "optional", 50),
                Map.of("PAR-01", 2, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1), 0L, null, null);
    }

    private void assertNoActiveTransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    private static PracticalAttemptProblemException studentGitProblem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "The student has no Git account configured for the course provider");
        problem.setType(URI.create("https://tpi.utn.frc/errors/student-git-not-configured"));
        problem.setTitle("Unprocessable Entity");
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("error", "Unprocessable Entity");
        problem.setProperty("message", "The student has no Git account configured for the course provider");
        problem.setProperty("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        problem.setProperty("params", Map.of("provider", "github"));
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-10-21T10:48:31Z");
        return new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null);
    }

    private static PracticalAttemptProblemException baselineNotReadyProblem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The bug-fixing challenge has no ready baseline run yet");
        problem.setType(URI.create("https://tpi.utn.frc/errors/bug-fix-baseline-not-ready"));
        problem.setTitle("Conflict");
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("error", "Conflict");
        problem.setProperty("message", "The bug-fixing challenge has no ready baseline run yet");
        problem.setProperty("code", "PRACTICAL_BUG_FIX_BASELINE_NOT_READY");
        problem.setProperty("params", Map.of());
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-11-19T10:48:31Z");
        return new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null);
    }

    private static PracticalAttemptProblemException identityProblem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The student identity could not be resolved");
        problem.setType(URI.create("https://tpi.utn.frc/errors/identity-unavailable"));
        problem.setTitle("Service Unavailable");
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("error", "Service Unavailable");
        problem.setProperty("message", "The student identity could not be resolved");
        problem.setProperty("code", "SERVICE_UNAVAILABLE");
        problem.setProperty("params", Map.of("dependency", "identity"));
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-10-21T10:48:30Z");
        return new PracticalAttemptProblemException(HttpStatus.SERVICE_UNAVAILABLE, problem, null, null);
    }

    private static PracticalAttemptProblemException workspaceProvisioningProblem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The workspace is still being prepared");
        problem.setType(URI.create("https://tpi.utn.frc/errors/workspace-provisioning"));
        problem.setTitle("Service Unavailable");
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("error", "Service Unavailable");
        problem.setProperty("message", "The workspace is still being prepared");
        problem.setProperty("code", "PRACTICAL_WORKSPACE_PROVISIONING");
        problem.setProperty("params", Map.of());
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-11-02T09:12:05Z");
        return new PracticalAttemptProblemException(HttpStatus.SERVICE_UNAVAILABLE, problem, null, null);
    }

    private static PracticalAttemptProblemException permanent503Problem(String code, String typeSlug) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The workspace cannot be prepared with the current configuration");
        problem.setType(URI.create("https://tpi.utn.frc/errors/" + typeSlug));
        problem.setTitle("Service Unavailable");
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("error", "Service Unavailable");
        problem.setProperty("message", "The workspace cannot be prepared with the current configuration");
        problem.setProperty("code", code);
        problem.setProperty("params", Map.of());
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-11-02T09:12:06Z");
        return new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null);
    }
}
