package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.shared.error.AttemptOutsideWindowException;
import java.time.Duration;
import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleReservation;
import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.statusSignals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ReservedItemResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCategoryNotAllowedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCooldownActiveException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptsExhaustedException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions;
import ar.edu.utn.frc.tup.p4.attempts.service.OpeningRuleContext;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotCapture;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** PostgreSQL and HTTP scenarios for the independent attempt opening capability. */
@AutoConfigureMockMvc
@SpringBootTest(classes = {ChallengeWebFixture.class, AttemptConfiguration.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptOpeningScenariosTest {
    private static final UUID STUDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PROFESSOR = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID NODE = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 20, 12, 0);
    private static final String OPEN_ROUTE = "/api/engine-challenge/challenges/%s/intentos";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptOpeningScenariosTest.class);

    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired PracticalContentReceiptRepository receipts;
    @Autowired OutboxEventRepository outboxEvents;
    @Autowired AttemptOpeningService service;
    @Autowired AttemptOpeningTransactions transactions;
    @Autowired AttemptExceptionalClosure exceptionalClosure;
    @Autowired MockMvc http;
    @MockitoBean AsyncProvisioningProperties asyncProvisioning;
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
        jdbc.execute("TRUNCATE practical_content_receipt, attempt, challenge_version, challenge, outbox_event CASCADE");
        when(publicationRevision.isPublicationUsable(any())).thenReturn(true);
        when(courseAiClient.isAiEnabled(any(), any())).thenReturn(true);
        when(parameters.forCourse(any(), any())).thenReturn(rewardParameters());
        when(operations.checkEligibility(any(), any(), any()))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null);
                });
        when(operations.theoreticalContentExists(any(), any())).thenReturn(false);
        when(operations.reserve(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new ReservationOutcome(null, List.of());
        });
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            return null;
        }).when(operations).provision(any());
    }

    @Test
    void publishedStartedAttemptResumesWithItsPinnedVersionAndStoredContext() {
        ChallengeVersionEntity original = challenge(ChallengeType.PRACTICAL, 1, 2);
        ChallengeVersionEntity revised = version(original.getChallengeId(), 2, 3);
        ChallengeEntity challenge = challenges.findById(original.getChallengeId()).orElseThrow();
        challenge.setCurrentVersion(2);
        challenges.saveAndFlush(challenge);
        AttemptEntity active = attempt(original, COURSE, AttemptStatus.STARTED, ChallengeCategory.NORMAL, 1);

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challenge.getId(), request(COURSE, UUID.randomUUID(),
                AttemptType.LLM));

        assertThat(response.attemptId()).isEqualTo(active.getId());
        assertThat(response.challengeVersionId()).isEqualTo(original.getId());
        assertThat(response.attemptNumber()).isEqualTo(1);
        assertThat(response.startedAt()).isEqualTo(active.getStartedAt());
        assertThat(revised.getId()).isNotEqualTo(original.getId());
        verify(operations, never()).checkEligibility(any(), any(), any());
        verify(operations, never()).reserve(any());
        verify(operations, never()).provision(any());
    }

    @Test
    void archivedChallengeResumesAnActiveAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        AttemptEntity active = attempt(current, COURSE, AttemptStatus.STARTED, ChallengeCategory.NORMAL, 1);
        ChallengeEntity challenge = challenges.findById(current.getChallengeId()).orElseThrow();
        challenge.setArchivedAt(CREATED_AT.plusDays(1));
        challenges.saveAndFlush(challenge);

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                challenge.getId(), request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.attemptId()).isEqualTo(active.getId());
        assertThat(attempts.findById(active.getId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(operations, never()).checkEligibility(any(), any(), any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = 2)
    void unavailableCurrentVersionDoesNotBlockResume(Integer versionNumber) {
        ChallengeVersionEntity pinned = challenge(ChallengeType.PRACTICAL, 1, 2);
        AttemptEntity active = attempt(pinned, COURSE, AttemptStatus.STARTED, ChallengeCategory.NORMAL, 1);
        ChallengeEntity challenge = challenges.findById(pinned.getChallengeId()).orElseThrow();
        challenge.setCurrentVersion(versionNumber);
        challenges.saveAndFlush(challenge);

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                challenge.getId(), request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.attemptId()).isEqualTo(active.getId());
        AttemptEntity unchanged = attempts.findById(active.getId()).orElseThrow();
        assertThat(unchanged.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(unchanged.getStartedAt()).isEqualTo(active.getStartedAt());
        assertThat(unchanged.getChallengeVersionId()).isEqualTo(pinned.getId());
        verify(operations, never()).checkEligibility(any(), any(), any());
        verify(operations, never()).reserve(any());
        verify(operations, never()).provision(any());
    }

    @Test
    void openingWithoutANodeCannotCreateAnAttemptOrUseTheChallengeAsFallback() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, null, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(ValidationException.class, exception ->
                        assertThat(exception.getField()).isEqualTo("nodeId"))
                .hasMessage("Roadmap node is required");
        assertThatThrownBy(() -> provision(STUDENT, current.getChallengeId(),
                COURSE, null, ChallengeCategory.NORMAL, captured()))
                .isInstanceOfSatisfying(ValidationException.class, exception ->
                        assertThat(exception.getField()).isEqualTo("nodeId"))
                .hasMessage("Roadmap node is required");

        assertThat(attempts.count()).isZero();
        verify(operations, never()).checkEligibility(any(), any(), any());
        verify(operations, never()).reserve(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"prerequisite_pending", "group_restricted", "date_restricted",
            "unit_prerequisite_pending", "origin_unavailable", "future_restriction"})
    void roadmapDenialPreservesItsReasonAndDoesNotCreateAnAttempt(String reason) {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenReturn(new AttemptEligibility(false, reason));

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(StudentNotEligibleException.class, exception ->
                        assertThat(exception.getReason()).isEqualTo(reason));

        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE)).isZero();
        verify(operations, never()).reserve(any());
    }

    @Test
    void pendingCorrectionBlocksOpeningBeforeEligibilityCheck() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        attempt(current, COURSE, AttemptStatus.SUBMITTED, ChallengeCategory.NORMAL, 1);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(ActiveAttemptExistsException.class);

        verify(operations, never()).checkEligibility(any(), any(), any());
        verify(operations, never()).reserve(any());
    }

    @Test
    void pendingManualGradeBlocksOpeningBeforeEligibilityCheck() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        attempt(current, COURSE, AttemptStatus.PENDING_MANUAL, ChallengeCategory.NORMAL, 1);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(ActiveAttemptExistsException.class);

        verify(operations, never()).checkEligibility(any(), any(), any());
        verify(operations, never()).reserve(any());
    }

    @Test
    void activeKeyConstraintRejectsDuplicatePendingManualRowOnRealPostgresql() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        attempt(current, COURSE, AttemptStatus.PENDING_MANUAL, ChallengeCategory.NORMAL, 1);

        assertThatThrownBy(() -> attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID()).studentId(STUDENT)
                .challengeId(current.getChallengeId()).challengeVersionId(current.getId())
                .courseId(COURSE).nodeId(NODE).category(ChallengeCategory.NORMAL)
                .attemptNumber(2).status(AttemptStatus.PENDING_MANUAL)
                .startedAt(CREATED_AT.minusHours(1)).createdBy(STUDENT).createdAt(CREATED_AT.minusHours(1))
                .build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void missingStudentGitLeavesNoAttemptReceiptOutboxOrReservation() {
        when(asyncProvisioning.enabled()).thenReturn(true);
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "The student has no Git account configured for the course provider");
        problem.setProperty("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        doThrow(new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null))
                .when(operations).requireStudentGitEligibility(
                        STUDENT, COURSE, challengeId, TestOrganizations.TEST_ORGANIZATION);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class,
                        exception -> assertThat(exception.getProblem().getStatus())
                                .isEqualTo(422));

        assertThat(attempts.count()).isZero();
        assertThat(receipts.count()).isZero();
        assertThat(outboxEvents.count()).isZero();
        verify(operations, never()).reserve(any());
        verify(operations, never()).provision(any());
    }

    @Test
    void reservationFailureLeavesTheCommittedProvisioningIdentityRetryable() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        ResponseStatusException unavailable = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        when(operations.reserve(any())).thenThrow(unavailable);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL))).isSameAs(unavailable);

        AttemptEntity pending = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.PROVISIONING).orElseThrow();
        assertThat(pending.getStartedAt()).isNull();
        assertThat(pending.getWorkspacePreparationError()).isNull();
        assertThat(pending.getWorkspacePreparationFailedAt()).isNull();
        verify(operations, never()).provision(any());
    }

    /**
     * Verifies that the obligatoriness the Roadmap gate reports is what reaches the
     * committed attempt, taking precedence over the challenge version (G09-HU39):
     * the flag is server-to-server data, never the student's.
     */
    @Test
    void gateReportedObligatorinessIsPersistedOnTheCommittedAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null, false);
                });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity opened = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(opened.getIsMandatory()).isFalse();
        assertThat(opened.getIsMandatory()).isNotEqualTo(current.getMandatory());
    }

    /**
     * Verifies that an agnostic version (G09-HU39 keeps {@code mandatory} null on new
     * versions) opened while the gate stays silent commits {@code is_mandatory = false}:
     * the column is NOT NULL, so the reward reads the optional amount instead of
     * guessing, and Roadmap reporting {@code true} is the only way an attempt becomes
     * mandatory.
     */
    @Test
    void agnosticVersionAndSilentGateCommitTheAttemptAsNotMandatory() {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(STUDENT)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(STUDENT).createdAt(CREATED_AT.minusDays(1)).build());
        ChallengeVersionEntity agnostic = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1)
                .title("Agnostic catalog").difficulty(ChallengeDifficulty.MEDIUM).retries(2)
                .approvalThreshold(60).createdBy(STUDENT).createdAt(CREATED_AT.minusDays(1)).build());
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(agnostic.getMandatory()).isNull();
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getIsMandatory()).isFalse();
    }

    /**
     * Verifies that a legacy version keeps deciding for itself while Roadmap does not
     * report the flag: the fallback is the version value, not a fabricated default.
     */
    @Test
    void legacyVersionObligatorinessIsKeptWhenTheGateDoesNotReport() {
        ChallengeVersionEntity legacy = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                legacy.getChallengeId(), UUID.randomUUID(), CREATED_AT));

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, legacy.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(legacy.getMandatory()).isTrue();
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getIsMandatory()).isTrue();
    }

    @Test
    void historicalCompletedAndFailedAttemptsRemainUnchangedWhileTheNextAttemptOpens() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        String frozenSnapshot = AttemptParameterFixtures.rewardSnapshot();
        AttemptEntity completed = attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        completed.setCompletedAt(CREATED_AT.plusMinutes(10));
        completed.setExperience(777);
        completed.setRewardParametersSnapshot(frozenSnapshot);
        attempts.saveAndFlush(completed);
        AttemptEntity failed = attempt(current, COURSE, AttemptStatus.FAILED, ChallengeCategory.NORMAL, 2);
        failed.setCompletedAt(CREATED_AT.plusMinutes(20));
        failed.setClosureReason("EXPIRED");
        failed.setRewardParametersSnapshot(frozenSnapshot);
        attempts.saveAndFlush(failed);

        AttemptResponse next = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, UUID.randomUUID(), AttemptType.NORMAL));

        assertThat(next.attemptId()).isNotIn(completed.getId(), failed.getId());
        assertThat(next.attemptNumber()).isEqualTo(3);
        assertThat(next.status()).isEqualTo(AttemptStatus.STARTED);
        ArgumentCaptor<AttemptProvisioningContext> context = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        assertThat(context.getValue().attemptId()).isEqualTo(next.attemptId());

        assertThat(attempts.findById(completed.getId()).orElseThrow()).satisfies(persisted -> {
            assertThat(persisted.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
            assertThat(persisted.getCompletedAt()).isEqualTo(CREATED_AT.plusMinutes(10));
            assertThat(persisted.getExperience()).isEqualTo(777);
            assertThat(persisted.getRewardParametersSnapshot()).isEqualTo(frozenSnapshot);
        });
        assertThat(attempts.findById(failed.getId()).orElseThrow()).satisfies(persisted -> {
            assertThat(persisted.getStatus()).isEqualTo(AttemptStatus.FAILED);
            assertThat(persisted.getClosureReason()).isEqualTo("EXPIRED");
            assertThat(persisted.getCompletedAt()).isEqualTo(CREATED_AT.plusMinutes(20));
            assertThat(persisted.getRewardParametersSnapshot()).isEqualTo(frozenSnapshot);
        });
    }

    @Test
    void failedProvisioningCommitsAndRetryUsesTheSameCourseAndAttemptIdentity() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        UUID itemId = UUID.randomUUID();
        when(operations.reserve(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new ReservationOutcome(null, List.of(sampleReservation(itemId, null)));
        });
        AtomicInteger provisionAttempts = new AtomicInteger();
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            if (provisionAttempts.getAndIncrement() == 0) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_CONFLICT",
                        HttpStatus.CONFLICT, "workspace not confirmed");
            }
            return null;
        }).when(operations).provision(any());

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        AttemptEntity pending = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE, AttemptStatus.PROVISIONING).orElseThrow();
        assertThat(pending.getChallengeVersionId()).isEqualTo(current.getId());
        assertThat(pending.getStartedAt()).isNull();
        assertThat(pending.getRewardParametersSnapshot()).contains("xpByDifficulty");
        assertThat(pending.getWorkspacePreparationError()).isEqualTo("PRACTICAL_ATTEMPT_CONFLICT");
        assertThat(pending.getWorkspacePreparationFailedAt()).isNotNull();
        LocalDateTime failureTime = pending.getWorkspacePreparationFailedAt();

        UUID changedCourse = UUID.randomUUID();
        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(changedCourse, UUID.randomUUID(), AttemptType.LLM));

        assertThat(response.attemptId()).isNotEqualTo(pending.getId());
        assertThat(response.courseId()).isEqualTo(changedCourse);
        assertThat(response.attemptNumber()).isNull();
        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(started.getStartedAt()).isNull();

        AttemptResponse resumed = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, UUID.randomUUID(), AttemptType.LLM));
        assertThat(resumed.attemptId()).isEqualTo(pending.getId());
        assertThat(resumed.status()).isEqualTo(AttemptStatus.STARTED);
        AttemptEntity activated = attempts.findById(pending.getId()).orElseThrow();
        assertThat(activated.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(activated.getUsedItems()).isEqualTo(itemId.toString());
        assertThat(activated.getNodeId()).isEqualTo(NODE);
        assertThat(activated.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(activated.getWorkspacePreparationError()).isEqualTo("PRACTICAL_ATTEMPT_CONFLICT");
        assertThat(activated.getWorkspacePreparationFailedAt()).isEqualTo(failureTime);
        assertThat(provisionAttempts).hasValue(3);
        verify(operations).checkEligibility(STUDENT, COURSE, NODE);
        verify(operations, times(2)).checkEligibility(any(), any(), any());
        ArgumentCaptor<AttemptProvisioningContext> reserved = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(3)).reserve(reserved.capture());
        assertThat(reserved.getAllValues()).extracting(AttemptProvisioningContext::attemptId)
                .contains(pending.getId());
        assertThat(reserved.getAllValues()).extracting(AttemptProvisioningContext::courseId)
                .contains(COURSE, changedCourse);
        assertThat(reserved.getAllValues()).extracting(AttemptProvisioningContext::category)
                .containsOnly(ChallengeCategory.NORMAL, ChallengeCategory.LLM);
    }

    @Test
    void resumedProvisioningSendsTheCourseSectionFrozenOnTheAttemptWithoutAskingTheGateAgain() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        UUID section = UUID.randomUUID();
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation ->
                new AttemptEligibility(true, null, null, null, null, null, false, null, section, null, null));
        AtomicInteger provisionAttempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (provisionAttempts.getAndIncrement() == 0) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_CONFLICT",
                        HttpStatus.CONFLICT, "workspace not confirmed");
            }
            return null;
        }).when(operations).provision(any());

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(PracticalAttemptProvisioningException.class);
        AttemptEntity pending = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE, AttemptStatus.PROVISIONING)
                .orElseThrow();
        assertThat(pending.getCourseSectionId()).isEqualTo(section);

        AttemptResponse resumed = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(resumed.attemptId()).isEqualTo(pending.getId());
        assertThat(resumed.status()).isEqualTo(AttemptStatus.STARTED);
        verify(operations, times(1)).checkEligibility(any(), any(), any());
        ArgumentCaptor<AttemptProvisioningContext> sent = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(2)).provision(sent.capture());
        assertThat(sent.getAllValues()).extracting(AttemptProvisioningContext::courseSectionId)
                .containsExactly(section, section);
    }

    @Test
    void terminalWorkspaceFailureCancelsTheAttemptAndFreesTheNextOpening() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        AtomicInteger provisionAttempts = new AtomicInteger();
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            if (provisionAttempts.getAndIncrement() == 0) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_WORKSPACE_FAILED",
                        HttpStatus.SERVICE_UNAVAILABLE, "The workspace could not be prepared; start a new attempt",
                        null, true);
            }
            return null;
        }).when(operations).provision(any());

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        // The persisted state, not only the call to the closure, proves the student is
        // not left with a PROVISIONING row the next opening would resume forever.
        AttemptEntity rejected = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE, AttemptStatus.FAILED).orElseThrow();
        assertThat(rejected.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(rejected.getStartedAt()).isNull();
        assertThat(rejected.getCountsTowardBudget()).isFalse();
        assertThat(rejected.getWorkspacePreparationError()).isEqualTo("PRACTICAL_WORKSPACE_FAILED");
        assertThat(businessEvents(outboxEvents.findByAggregateId(rejected.getId())))
                .extracting(OutboxEventEntity::getEventType)
                .containsExactly(ChallengeEventTypes.CHALLENGE_ABORTED);

        AttemptResponse retry = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(retry.attemptId()).isNotEqualTo(rejected.getId());
        assertThat(retry.status()).isEqualTo(AttemptStatus.STARTED);
        // The cancelled row does not consume a retry, so the new identity restarts at 1.
        assertThat(retry.attemptNumber()).isEqualTo(1);
        assertThat(provisionAttempts).hasValue(2);
    }

    @Test
    void definitiveRejectionCancelsTheAttemptAndTheNextOpeningCreatesANewIdentity() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, "The challenge template has not been saved yet");
        problem.setType(URI.create("https://tpi.utn.frc/errors/challenge-template-not-ready"));
        problem.setProperty("code", "PRACTICAL_TEMPLATE_NOT_READY");
        AtomicInteger provisionAttempts = new AtomicInteger();
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            if (provisionAttempts.getAndIncrement() == 0) {
                throw new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null);
            }
            return null;
        }).when(operations).provision(any());

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(PracticalAttemptProblemException.class);

        AttemptEntity rejected = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE, AttemptStatus.FAILED).orElseThrow();
        assertThat(rejected.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(rejected.getCountsTowardBudget()).isFalse();
        assertThat(rejected.getWorkspacePreparationError()).isEqualTo("PRACTICAL_TEMPLATE_NOT_READY");
        assertThat(rejected.getWorkspacePreparationFailedAt()).isNotNull();
        assertThat(businessEvents(outboxEvents.findByAggregateId(rejected.getId())))
                .extracting(OutboxEventEntity::getEventType)
                .containsExactly(ChallengeEventTypes.CHALLENGE_ABORTED);

        // With the cause gone, the same student opens a new attempt of the same challenge:
        // the cancelled row neither blocks the opening nor consumes a retry.
        AttemptResponse retry = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(retry.attemptId()).isNotEqualTo(rejected.getId());
        assertThat(retry.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(retry.attemptNumber()).isEqualTo(1);
        assertThat(provisionAttempts).hasValue(2);
    }

    @Test
    void definitiveRejectionOfARecoveryCancelsItAndTheNextOpeningCreatesANewIdentity() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenReturn(new AttemptEligibility(true, null, null, AttemptType.LIVES));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, "The challenge template has not been saved yet");
        problem.setProperty("code", "PRACTICAL_TEMPLATE_NOT_READY");
        AtomicInteger provisionAttempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (provisionAttempts.getAndIncrement() == 0) {
                throw new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null);
            }
            return null;
        }).when(operations).provision(any());

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(PracticalAttemptProblemException.class);

        AttemptEntity rejected = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE, AttemptStatus.FAILED).orElseThrow();
        assertThat(rejected.getCategory()).isEqualTo(ChallengeCategory.RECOVERY);
        assertThat(rejected.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(businessEvents(outboxEvents.findByAggregateId(rejected.getId())))
                .extracting(OutboxEventEntity::getEventType)
                .containsExactly(ChallengeEventTypes.CHALLENGE_ABORTED);

        AttemptResponse retry = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(retry.attemptId()).isNotEqualTo(rejected.getId());
        assertThat(retry.status()).isEqualTo(AttemptStatus.STARTED);
        verify(operations, never()).reserve(any());
    }

    @Test
    void expiredProvisioningCommitsCancellationAndReservedResourcesBeforeReturningConflict() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), null, CREATED_AT));
        AttemptEntity pending = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);
        pending.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        attempts.saveAndFlush(pending);
        UUID itemId = UUID.randomUUID();
        String holdId = holdFor(pending.getId());
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(holdId, List.of(sampleReservation(itemId, null))));

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(AttemptAlreadyClosedException.class);

        AttemptEntity closed = attempts.findById(pending.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getStartedAt()).isNull();
        assertThat(closed.getLifeHoldId()).isEqualTo(holdId);
        assertThat(businessEvents(outboxEvents.findByAggregateId(pending.getId()))).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED);
            assertThat(event.getPayload()).contains(itemId.toString());
        });
    }

    @Test
    void latePracticalWorkspaceFailureDoesNotOverwriteAnActivatedAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        AttemptEntity pending = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);

        transactions.activate(pending.getId(), ChallengeType.PRACTICAL, List.of(), null);
        transactions.recordPracticalWorkspaceFailure(pending.getId(), "PRACTICAL_ATTEMPT_UNAVAILABLE", null);

        AttemptEntity activated = attempts.findById(pending.getId()).orElseThrow();
        assertThat(activated.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(activated.getWorkspacePreparationError()).isNull();
        assertThat(activated.getWorkspacePreparationFailedAt()).isNull();
    }

    @Test
    void theoreticalContentGetRunsOutsideTheTransactionAndRecordsTheReceipt() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        when(operations.theoreticalContentExists(any(), any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return true;
        });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getNodeId()).isEqualTo(NODE);
        assertThat(receipts.findById(current.getChallengeId())).isPresent();
        verify(operations).theoreticalContentExists(any(), any());
    }

    @Test
    void openingPersistsRoadmapMandatoryAndFallsBackToTheVersion() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), null, CREATED_AT));
        when(operations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(true, null, false));

        AttemptResponse optional = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL, true));

        assertThat(attempts.findById(optional.attemptId()).orElseThrow().getIsMandatory()).isFalse();

        when(operations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(true, null, null));
        AttemptResponse inherited = service.start(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL, null));

        assertThat(attempts.findById(inherited.attemptId()).orElseThrow().getIsMandatory()).isTrue();
    }

    @Test
    void theoreticalFallbackRetainsAReceiptCommittedDuringTheRemoteQuery() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        UUID eventId = UUID.randomUUID();
        when(operations.theoreticalContentExists(any(), any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, eventId, CREATED_AT));
            return true;
        });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(receipts.findById(challengeId).orElseThrow().getEventId()).isEqualTo(eventId);
        assertThat(receipts.count()).isEqualTo(1);
        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE)).isEqualTo(1);
    }

    @Test
    void theoreticalProvisioningRetryKeepsItsPersistedIdentityAndOriginalContext() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, null, CREATED_AT));
        UUID itemId = UUID.randomUUID();
        when(operations.reserve(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new ReservationOutcome(null, List.of(sampleReservation(itemId, null)));
        });
        AtomicInteger provisions = new AtomicInteger();
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            if (provisions.getAndIncrement() == 0) {
                throw new TheoreticalAttemptProvisioningException("THEORETICAL_ATTEMPT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE, "attempt not confirmed");
            }
            return null;
        }).when(operations).provision(any());

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class);
        AttemptEntity pending = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE, AttemptStatus.PROVISIONING).orElseThrow();
        assertThat(pending.getStartedAt()).isNull();
        assertThat(pending.getWorkspacePreparationError()).isNull();
        assertThat(pending.getWorkspacePreparationFailedAt()).isNull();

        AttemptResponse resumed = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, UUID.randomUUID(), AttemptType.LLM));

        assertThat(resumed.attemptId()).isEqualTo(pending.getId());
        assertThat(resumed.status()).isEqualTo(AttemptStatus.STARTED);
        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStartedAt()).isNotNull();
        assertThat(started.getUsedItems()).isEqualTo(itemId.toString());
        assertThat(started.getNodeId()).isEqualTo(NODE);
        assertThat(started.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(provisions).hasValue(2);
        verify(operations).checkEligibility(STUDENT, COURSE, NODE);
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(2)).provision(contexts.capture());
        assertThat(contexts.getAllValues()).extracting(AttemptProvisioningContext::attemptId)
                .containsOnly(pending.getId());
        assertThat(contexts.getAllValues()).extracting(AttemptProvisioningContext::category)
                .containsOnly(ChallengeCategory.NORMAL);
        verify(operations, times(2)).reserve(any());
    }

    @Test
    void lifeIsAtStakeOnTheLastNormalAttemptButNeverOnLlmOrRecovery() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse first = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));
        complete(first.attemptId());
        AttemptResponse last = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));
        complete(last.attemptId());
        AttemptResponse llm = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.LLM));
        complete(llm.attemptId());
        AttemptResponse recovery = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.LIVES));

        assertThat(attempts.findById(first.attemptId()).orElseThrow().getLifeHoldId()).isNull();
        assertThat(attempts.findById(last.attemptId()).orElseThrow().getLifeHoldId())
                .isEqualTo(holdFor(last.attemptId()));
        assertThat(attempts.findById(llm.attemptId()).orElseThrow().getLifeHoldId()).isNull();
        assertThat(attempts.findById(recovery.attemptId()).orElseThrow()).satisfies(persisted -> {
            assertThat(persisted.getStatus()).isEqualTo(AttemptStatus.STARTED);
            assertThat(persisted.getLifeHoldId()).isNull();
        });
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(3)).reserve(contexts.capture());
        assertThat(contexts.getAllValues())
                .extracting(AttemptProvisioningContext::attemptId, AttemptProvisioningContext::lifeAtStake)
                .containsExactly(tuple(first.attemptId(), false), tuple(last.attemptId(), true),
                        tuple(llm.attemptId(), false));
    }

    @Test
    void lifeAtStakeAppliesFromTheLastBudgetedAttemptOnwards() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse first = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));
        complete(first.attemptId());
        AttemptResponse last = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));
        complete(last.attemptId());
        AttemptResponse paidWithALife = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(paidWithALife.attemptId()).orElseThrow();
        assertThat(stored.getAttemptNumber()).isEqualTo(3);
        assertThat(stored.getLifeHoldId()).isEqualTo(holdFor(paidWithALife.attemptId()));
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(3)).reserve(contexts.capture());
        assertThat(contexts.getAllValues())
                .extracting(AttemptProvisioningContext::attemptId, AttemptProvisioningContext::lifeAtStake)
                .containsExactly(tuple(first.attemptId(), false), tuple(last.attemptId(), true),
                        tuple(paidWithALife.attemptId(), true));
    }

    @Test
    void aRepeatOfAnApprovedChallengeStakesNoLife() {
        // One retry: the second attempt stakes a life unless the student already approved.
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse first = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));
        approve(first.attemptId());
        AttemptResponse repeat = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(repeat.attemptId()).orElseThrow();
        assertThat(stored.getAttemptNumber()).isEqualTo(2);
        assertThat(stored.getLifeHoldId()).as("a repeat cannot lose what it cannot win").isNull();
        assertThat(transactions.lifeAtStake(stored)).isFalse();
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(2)).reserve(contexts.capture());
        assertThat(contexts.getAllValues())
                .extracting(AttemptProvisioningContext::attemptId, AttemptProvisioningContext::lifeAtStake)
                .containsExactly(tuple(first.attemptId(), false), tuple(repeat.attemptId(), false));
    }

    @Test
    void aNodeRetryBudgetLoweredAfterTheFirstAttemptAppliesToTheNextOne() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 3);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.NORMAL,
                        new NodeCustomParameters(null, 3, null, false), false));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse first = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));
        complete(first.attemptId());

        // The professor lowers the node budget to zero: the per-course override wins over the
        // challenge's own retries and applies to the next opening, which pays with a life.
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.NORMAL,
                        new NodeCustomParameters(null, 0, null, false), false));

        AttemptResponse second = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(second.attemptId()).orElseThrow();
        assertThat(stored.getAttemptNumber()).isEqualTo(2);
        assertThat(stored.getEffectiveRetries()).isZero();
        assertThat(stored.getLifeHoldId()).isEqualTo(holdFor(second.attemptId()));
        assertThat(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId,
                COURSE, ChallengeCategory.NORMAL)).isEqualTo(2);
    }

    @Test
    void theNodeBudgetIsStillCappedByTheCohortCeilingOnLaterAttempts() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 3);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        OpeningOverrides overrides = new OpeningOverrides(null,
                new NodeCustomParameters(null, 3, null, false));

        AttemptEntity first = transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, NODE),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(1), overrides, false);
        complete(first.getId());

        AttemptEntity second = transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, NODE),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(1), overrides, false);

        assertThat(second.getEffectiveRetries()).as("cohort PAR-13 caps the node override").isEqualTo(1);
        assertThat(transactions.lifeAtStake(second)).as("second attempt is past the budget").isTrue();
        complete(second.getId());

        assertThat(transactions.requireOpeningRules(
                STUDENT, current.getChallengeId(), COURSE, AttemptType.NORMAL, AttemptType.NORMAL,
                overrides, new OpeningRuleContext(captured(1), false)))
                .as("the pre-check applies the same cohort ceiling and admits a NORMAL attempt that pays with a life")
                .isEqualTo(ChallengeCategory.NORMAL);
        AttemptEntity third = transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, NODE),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(1), overrides, false);
        assertThat(third.getAttemptNumber()).isEqualTo(3);
        assertThat(third.getEffectiveRetries()).as("the cohort ceiling still caps the node override").isEqualTo(1);
        assertThat(transactions.lifeAtStake(third)).isTrue();
        complete(third.getId());

        assertThatThrownBy(() -> transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, NODE),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, true), captured(1), overrides, false))
                .as("an exam cannot pay with a life")
                .isInstanceOf(AttemptsExhaustedException.class);
    }

    @Test
    void examAttemptKeepsItsNormalNumberButNeverPutsALifeAtStake() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.EXAM, null, true));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse first = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));
        complete(first.attemptId());
        AttemptResponse exam = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.EXAM));

        AttemptEntity persisted = attempts.findById(exam.attemptId()).orElseThrow();
        assertThat(persisted.isExam()).isTrue();
        assertThat(persisted.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(persisted.getAttemptNumber()).isEqualTo(2);
        assertThat(persisted.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(persisted.getLifeHoldId()).isNull();
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(2)).reserve(contexts.capture());
        assertThat(contexts.getAllValues())
                .extracting(AttemptProvisioningContext::attemptId, AttemptProvisioningContext::lifeAtStake)
                .containsExactly(tuple(first.attemptId(), false), tuple(exam.attemptId(), false));
    }

    @Test
    void aClientCannotTurnAGateNormalAttemptIntoAnExamToSkipTheLife() {
        // The last attempt of a normal challenge stakes a life: if the request could
        // declare it an exam, the student would skip the life it owes.
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 0);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.NORMAL, null, false));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse attempt = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.EXAM));

        AttemptEntity persisted = attempts.findById(attempt.attemptId()).orElseThrow();
        assertThat(persisted.isExam()).isFalse();
        assertThat(persisted.getLifeHoldId()).isEqualTo(holdFor(persisted.getId()));
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(contexts.capture());
        assertThat(contexts.getValue().lifeAtStake()).isTrue();
    }

    @Test
    void aGateThatReportsAnExamWinsOverANormalRequest() {
        // The legitimate case: the editor opened the exam as a challenge and the gate
        // recognises it. The NORMAL request does not take the life exemption away.
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 0);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.EXAM, null, true));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse attempt = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity persisted = attempts.findById(attempt.attemptId()).orElseThrow();
        assertThat(persisted.isExam()).isTrue();
        assertThat(persisted.getLifeHoldId()).isNull();
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(contexts.capture());
        assertThat(contexts.getValue().lifeAtStake()).isFalse();
    }

    @Test
    void aGateThatOnlyReportsTheExamFlagAlsoSkipsTheLife() {
        // Rollout window: Roadmap does not send attempt_type EXAM yet, only is_exam=true.
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 0);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.NORMAL, null, true));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse attempt = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity persisted = attempts.findById(attempt.attemptId()).orElseThrow();
        assertThat(persisted.isExam()).isTrue();
        assertThat(persisted.getLifeHoldId()).isNull();
    }

    @Test
    void aSilentGateDoesNotTrustTheExamOfTheRequest() {
        // Silent gate (old Roadmap or degraded answer): the request cannot exempt the life.
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 0);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(true, null));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse attempt = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.EXAM));

        AttemptEntity persisted = attempts.findById(attempt.attemptId()).orElseThrow();
        assertThat(persisted.isExam()).isFalse();
        assertThat(persisted.getLifeHoldId()).isEqualTo(holdFor(persisted.getId()));
    }

    @Test
    void examAttemptCountsTowardsTheNormalAttemptBudget() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 0);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.EXAM, null, true));

        AttemptResponse exam = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.EXAM));
        complete(exam.attemptId());

        assertThat(exam.attemptNumber()).isEqualTo(1);
        assertThat(attempts.findById(exam.attemptId()).orElseThrow().isExam()).isTrue();
        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.EXAM)))
                .isInstanceOf(AttemptsExhaustedException.class);
    }

    @Test
    void examAttemptTypeIsAcceptedOnTheWireAndNeverStakesALife() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(any(), any(), any())).thenReturn(
                new AttemptEligibility(true, null, null, AttemptType.EXAM, null, true));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });
        AttemptResponse first = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));
        complete(first.attemptId());
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"EXAM\"}";

        http.perform(studentPost(challengeId, body, STUDENT, "STUDENT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attempt_number").value(2))
                .andExpect(jsonPath("$.status").value("STARTED"));

        AttemptEntity exam = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE, AttemptStatus.STARTED).orElseThrow();
        assertThat(exam.isExam()).isTrue();
        assertThat(exam.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(exam.getLifeHoldId()).isNull();
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(2)).reserve(contexts.capture());
        assertThat(contexts.getAllValues())
                .extracting(AttemptProvisioningContext::attemptId, AttemptProvisioningContext::lifeAtStake)
                .containsExactly(tuple(first.attemptId(), false), tuple(exam.getId(), false));
    }

    @Test
    void attemptTypeTheChallengeDoesNotAllowIsRefusedAfterTheGateButBeforeProvisioning() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(false);
        versions.saveAndFlush(current);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(), request(COURSE, NODE, AttemptType.LLM)))
                .isInstanceOfSatisfying(AttemptCategoryNotAllowedException.class,
                        refused -> assertThat(refused.getCategory()).isEqualTo(ChallengeCategory.LLM));

        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE)).isZero();
        // The gate decides the type (issue #323), so it answers first; the refusal still
        // lands before any content, Accounting or provisioning call.
        verify(operations).checkEligibility(any(), any(), any());
        verify(operations, never()).reserve(any());
        verify(operations, never()).provision(any());
    }

    @Test
    void gateReportedAttemptTypeIsPersistedOverTheRequestedOneAndSkipsTheAccountingReservation() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.LIVES);
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.RECOVERY);
        assertThat(stored.getAttemptNumber()).isNull();
        verify(operations, never()).reserve(any());
    }

    @Test
    void requestedRecoveryAttemptFollowsTheGateWhenItReportsANormalOne() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.NORMAL);
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.LIVES));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(stored.getAttemptNumber()).isEqualTo(1);
        verify(operations).reserve(any());
    }

    @Test
    void theGateReportedNormalTypeStakesTheLifeEvenWhenTheRequestAskedForRecovery() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 0);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.NORMAL);
        });
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.LIVES));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(stored.getAttemptNumber()).isEqualTo(2);
        assertThat(stored.getLifeHoldId()).isEqualTo(holdFor(opened.attemptId()));
        verify(operations).reserve(any());
    }

    @Test
    void anExhaustedRetryBudgetDoesNotRefuseARecoveryTheGateDecides() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 0);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.LIVES);
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.RECOVERY);
        assertThat(stored.getAttemptNumber()).isNull();
        verify(operations, never()).reserve(any());
    }

    @Test
    void theGateCanOpenANormalAttemptWhenTheChallengeDoesNotAllowTheRequestedLlmOne() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(false);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.NORMAL);
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.LLM));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(stored.getAttemptNumber()).isEqualTo(1);
        verify(operations).reserve(any());
    }

    @Test
    void aNoLivesNodeTheGateReportsAsLlmOpensWithoutEnablingAiOnAChallengeThatDisallowsIt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(false);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(courseAiClient.isAiEnabled(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.LLM, null, null, false, false, null, null, null);
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.LLM));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.LLM);
        assertThat(stored.getAttemptNumber()).isNull();
        ArgumentCaptor<AttemptProvisioningContext> captured =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captured.capture());
        assertThat(captured.getValue().llmAllowed()).isFalse();
    }

    @Test
    void anAllowedLlmRequestSurvivesAGateThatReportsNormal() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(true);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.NORMAL);
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.LLM));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.LLM);
        assertThat(stored.getAttemptNumber()).isNull();
    }

    @Test
    void aRecoveryTheGateDecidesOverridesAnAllowedLlmRequest() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(true);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            return new AttemptEligibility(true, null, null, AttemptType.LIVES);
        });

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.LLM));

        AttemptEntity stored = attempts.findById(opened.attemptId()).orElseThrow();
        assertThat(stored.getCategory()).isEqualTo(ChallengeCategory.RECOVERY);
        assertThat(stored.getAttemptNumber()).isNull();
        verify(operations, never()).reserve(any());
    }

    @Test
    void disallowingLlmLeavesNormalAttemptsUnaffected() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(false);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));

        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(opened.attemptNumber()).isEqualTo(1);
        assertThat(opened.status()).isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void openingWaitsForTheCooldownSinceTheLastClosedAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        current.setCooldownMinutes(30);
        versions.saveAndFlush(current);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        AttemptEntity closed = attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        closed.setCompletedAt(LocalDateTime.now().minusMinutes(10));
        closed = attempts.saveAndFlush(closed);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(AttemptCooldownActiveException.class);

        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE)).isEqualTo(1);
        verify(operations, never()).checkEligibility(any(), any(), any());

        closed.setCompletedAt(LocalDateTime.now().minusMinutes(31));
        attempts.saveAndFlush(closed);
        AttemptResponse next = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(next.attemptNumber()).isEqualTo(2);
        assertThat(next.status()).isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void cancelledAttemptsDoNotImposeTheCooldown() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 3);
        current.setCooldownMinutes(60);
        versions.saveAndFlush(current);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        AttemptEntity cancelled = attempt(current, COURSE, AttemptStatus.FAILED, ChallengeCategory.NORMAL, 1);
        cancelled.setClosureReason("CANCELLED");
        cancelled.setCompletedAt(LocalDateTime.now().minusMinutes(1));
        attempts.saveAndFlush(cancelled);

        AttemptResponse next = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(next.attemptNumber()).isEqualTo(2);
    }

    @Test
    void withoutACooldownTheNextAttemptOpensRightAfterTheLastOneCloses() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        AttemptEntity closed = attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        closed.setCompletedAt(LocalDateTime.now().minusSeconds(5));
        attempts.saveAndFlush(closed);

        AttemptResponse next = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(next.attemptNumber()).isEqualTo(2);
    }

    @Test
    void normalRetryBudgetIsCourseLocalAndIgnoresRecoveryAndLlmAttempts() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        UUID challengeId = current.getChallengeId();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
        attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.RECOVERY, null);
        attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.LLM, null);
        AttemptResponse next = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));
        UUID otherCourse = UUID.randomUUID();
        AttemptResponse independent = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(otherCourse, NODE, AttemptType.NORMAL));

        assertThat(next.attemptNumber()).isEqualTo(2);
        AttemptEntity completed = attempts.findById(next.attemptId()).orElseThrow();
        completed.setStatus(AttemptStatus.COMPLETED);
        completed.setCompletedAt(CREATED_AT);
        attempts.saveAndFlush(completed);
        assertThat(independent.attemptNumber()).isEqualTo(1);

        UUID exhaustedCourse = UUID.randomUUID();
        attempt(current, exhaustedCourse, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        attempt(current, exhaustedCourse, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 2);
        AttemptResponse paidWithALife = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(exhaustedCourse, NODE, AttemptType.NORMAL));
        assertThat(paidWithALife.attemptNumber()).isEqualTo(3);
    }

    @Test
    void staleTimeoutCannotCloseWhileTheSynchronousReservationIsInFlight() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        AttemptEntity pending = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);
        CountDownLatch reserving = new CountDownLatch(1);
        CountDownLatch finishReservation = new CountDownLatch(1);
        when(operations.reserve(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            reserving.countDown();
            if (!finishReservation.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Reservation was not released by the test");
            }
            return new ReservationOutcome("held-life", List.of());
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var opening = executor.submit(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                    current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL)));
            try {
                assertThat(reserving.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(attempts.findById(pending.getId()).orElseThrow().getReservationRequestedAt()).isNotNull();
                assertThat(exceptionalClosure.closeStaleProvisioningAsCancelled(
                        pending.getId(), LocalDateTime.now().plusHours(1), "TIMEOUT")).isFalse();
                assertThat(businessEvents(outboxEvents.findByAggregateId(pending.getId()))).isEmpty();
            } finally {
                finishReservation.countDown();
            }
            assertThat(opening.get(20, TimeUnit.SECONDS).attemptId()).isEqualTo(pending.getId());
        }
        AttemptEntity started = attempts.findById(pending.getId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getLifeHoldId()).isEqualTo("held-life");
    }

    @Test
    void ambiguousReservationSurvivesTimeoutAndResumesWithTheSameIdentity() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        AttemptEntity pending = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);
        when(operations.reserve(any())).thenThrow(new IllegalStateException("Lost reservation acknowledgement"))
                .thenReturn(new ReservationOutcome("replayed-hold", List.of()));
        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(exceptionalClosure.closeStaleProvisioningAsCancelled(
                pending.getId(), LocalDateTime.now().plusHours(1), "TIMEOUT")).isFalse();
        AttemptResponse resumed = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));
        assertThat(resumed.attemptId()).isEqualTo(pending.getId());
        assertThat(attempts.findById(pending.getId()).orElseThrow().getLifeHoldId()).isEqualTo("replayed-hold");
    }

    @Test
    void definitiveReservationRefusalCancelsTheOpeningWithoutSpendingTheRetryBudget() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        AttemptEntity pending = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);
        AccountingReservationRejectedException refused =
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null);
        when(operations.reserve(any())).thenThrow(refused)
                .thenReturn(new ReservationOutcome("fresh-hold", List.of()));

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL)))
                .isSameAs(refused);

        AttemptEntity cancelled = attempts.findById(pending.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(cancelled.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(cancelled.getCountsTowardBudget()).isFalse();
        assertThat(cancelled.getReservationConfirmedAt()).isNotNull();
        assertThat(cancelled.getReservedItemSnapshot()).isNull();
        assertThat(cancelled.getLifeHoldId()).isNull();
        assertThat(businessEvents(outboxEvents.findByAggregateId(pending.getId()))).singleElement()
                .satisfies(event -> assertThat(event.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED));

        AttemptResponse fresh = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(fresh.attemptId()).isNotEqualTo(pending.getId());
        assertThat(fresh.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(attempts.findById(fresh.attemptId()).orElseThrow().getAttemptNumber()).isEqualTo(1);
    }

    @Test
    void aDefinitiveRefusalNeverClearsAnAlreadyConfirmedReservation() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        AttemptEntity pending = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);
        UUID itemId = UUID.randomUUID();
        String holdId = holdFor(pending.getId());
        transactions.recordReservation(pending.getId(), List.of(sampleReservation(itemId, null)), holdId);
        when(operations.reserve(any()))
                .thenThrow(new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null));

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(AccountingReservationRejectedException.class);

        AttemptEntity cancelled = attempts.findById(pending.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(cancelled.getLifeHoldId()).isEqualTo(holdId);
        assertThat(cancelled.getReservedItemSnapshot()).hasSize(1);
        assertThat(businessEvents(outboxEvents.findByAggregateId(pending.getId()))).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED);
            assertThat(event.getPayload()).contains(itemId.toString());
        });
    }

    @Test
    void concurrentProvisioningResumesShareTheStoredIdentityAndActivateOnce() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        AttemptEntity pending = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);
        CyclicBarrier reservationsStarted = new CyclicBarrier(2);
        CyclicBarrier provisionsStarted = new CyclicBarrier(2);
        when(operations.reserve(any())).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            reservationsStarted.await(10, TimeUnit.SECONDS);
            return new ReservationOutcome(null, List.of());
        });
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            provisionsStarted.await(10, TimeUnit.SECONDS);
            return null;
        }).when(operations).provision(any());

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                    request(COURSE, NODE, AttemptType.NORMAL)));
            var second = executor.submit(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                    request(COURSE, UUID.randomUUID(), AttemptType.LLM)));
            AttemptResponse firstResponse = first.get(20, TimeUnit.SECONDS);
            AttemptResponse secondResponse = second.get(20, TimeUnit.SECONDS);

            assertThat(firstResponse.attemptId()).isEqualTo(pending.getId());
            assertThat(secondResponse.attemptId()).isEqualTo(pending.getId());
            assertThat(firstResponse.startedAt()).isNotNull();
            assertThat(secondResponse.startedAt()).isNotNull();
        }

        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE)).isEqualTo(1);
        assertThat(attempts.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(operations, never()).checkEligibility(any(), any(), any());
        ArgumentCaptor<AttemptProvisioningContext> contexts = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations, times(2)).reserve(contexts.capture());
        assertThat(contexts.getAllValues()).extracting(AttemptProvisioningContext::attemptId)
                .containsOnly(pending.getId());
        assertThat(contexts.getAllValues()).extracting(AttemptProvisioningContext::category)
                .containsOnly(ChallengeCategory.NORMAL);
        verify(operations, times(2)).provision(any());
    }

    @Test
    void concurrentEligibleOpensRetainTheObservedUniqueConflictRace() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        CyclicBarrier eligibilityBarrier = new CyclicBarrier(2);
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenAnswer(invocation -> {
            assertNoActiveTransaction();
            eligibilityBarrier.await(10, TimeUnit.SECONDS);
            return new AttemptEligibility(true, null);
        });

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> openConcurrently(current.getChallengeId()));
            var second = executor.submit(() -> openConcurrently(current.getChallengeId()));
            List<Object> outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            List<AttemptResponse> responses = outcomes.stream().filter(AttemptResponse.class::isInstance)
                    .map(AttemptResponse.class::cast).toList();
            List<ActiveAttemptExistsException> conflicts = outcomes.stream()
                    .filter(ActiveAttemptExistsException.class::isInstance)
                    .map(ActiveAttemptExistsException.class::cast).toList();

            assertThat(responses).hasSizeBetween(1, 2);
            assertThat(conflicts).hasSize(2 - responses.size());
            if (responses.size() == 2) {
                assertThat(responses.get(0).attemptId()).isEqualTo(responses.get(1).attemptId());
            }
        }

        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE)).isEqualTo(1);
        assertThat(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.STARTED)).isPresent();
    }

    @Test
    void startRouteKeepsStudentAuthorizationAndCreationResponse() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(post(OPEN_ROUTE.formatted(current.getChallengeId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        http.perform(studentPost(current.getChallengeId(), body, PROFESSOR, "PROFESSOR"))
                .andExpect(status().isForbidden());
        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attempt_id").isNotEmpty())
                .andExpect(jsonPath("$.challenge_version_id").value(current.getId().toString()))
                .andExpect(jsonPath("$.course_id").value(COURSE.toString()))
                .andExpect(jsonPath("$.attempt_number").value(1))
                .andExpect(jsonPath("$.status").value("STARTED"));
    }

    @Test
    void openingTimeLimitedChallengeSchedulesAttemptExpiredOutboxEventAndSetsExpiresAt() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        current.setTimeLimitMinutes(25);
        versions.saveAndFlush(current);

        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(response.startedAt()).isNotNull();
        assertThat(response.expiresAt()).isBefore(response.startedAt().plusMinutes(25));

        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getExpiresAt()).isEqualTo(response.expiresAt());

        List<OutboxEventEntity> scheduledEvents = businessEvents(outboxEvents.findByAggregateId(response.attemptId()));
        List<OutboxEventEntity> statusEvents = statusSignals(outboxEvents.findByAggregateId(response.attemptId()));
        assertThat(statusEvents).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(ChallengeEventTypes.ATTEMPT_STATUS_CHANGED);
            assertThat(event.getPayload()).contains("\"status\":\"STARTED\"");
        });
        assertThat(scheduledEvents).hasSize(1);

        OutboxEventEntity scheduled = scheduledEvents.getFirst();
        assertThat(scheduled.getAggregateType()).isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_TIMEOUT);
        assertThat(scheduled.getEventType()).isEqualTo(ChallengeEventTypes.ATTEMPT_EXPIRED);
        assertThat(scheduled.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(scheduled.getPublishAt()).isEqualTo(response.expiresAt().plusSeconds(30));
        assertThat(JsonPath.<String>read(scheduled.getPayload(), "$.payload.expired_at"))
                .isEqualTo(response.expiresAt().atZone(ZoneId.systemDefault()).toInstant().toString());
        assertThat(JsonPath.<String>read(scheduled.getPayload(), "$.payload.on_time_limit"))
                .isEqualTo("SUBMIT");
        assertThat(scheduled.getPayload())
                .contains(response.attemptId().toString())
                .contains(current.getChallengeId().toString())
                .contains("THEORETICAL");
    }

    @Test
    void openingChallengeWithoutTimeLimitLeavesExpiresAtNullAndSchedulesNoOutboxEvent() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        current.setTimeLimitMinutes(null);
        versions.saveAndFlush(current);

        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(response.expiresAt()).isNull();

        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getExpiresAt()).isNull();

        List<OutboxEventEntity> scheduledEvents = businessEvents(outboxEvents.findByAggregateId(response.attemptId()));
        assertThat(scheduledEvents).isEmpty();
        List<OutboxEventEntity> statusEvents = statusSignals(outboxEvents.findByAggregateId(response.attemptId()));
        assertThat(statusEvents).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(ChallengeEventTypes.ATTEMPT_STATUS_CHANGED);
            assertThat(event.getPayload()).contains("\"status\":\"STARTED\"");
        });
    }

    @Test
    void cooldownRefusalReachesTheClientWithTheAvailabilityTime() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        current.setCooldownMinutes(30);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        LocalDateTime closedAt = LocalDateTime.now().minusMinutes(10).truncatedTo(ChronoUnit.SECONDS);
        AttemptEntity closed = attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);
        closed.setCompletedAt(closedAt);
        attempts.saveAndFlush(closed);
        String availableAt = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                closedAt.plusMinutes(30).atZone(ZoneId.systemDefault()).toInstant().atOffset(ZoneOffset.UTC));
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-cooldown-active"))
                .andExpect(jsonPath("$.available_at").value(availableAt))
                .andExpect(jsonPath("$.detail").value("The next attempt can be opened from " + availableAt + "."))
                .andExpect(jsonPath("$.availableAt").doesNotExist());
    }

    @Test
    void refusedAttemptTypeReachesTheClientNamingTheType() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(false);
        versions.saveAndFlush(current);
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"LLM\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-type-not-allowed"))
                .andExpect(jsonPath("$.detail").value("This challenge does not allow LLM attempts."));
    }

    @Test
    void openingLlmAttemptRejectedWhenCourseCohortHasAiDisabled() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(true);
        versions.saveAndFlush(current);
        when(courseAiClient.isAiEnabled(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"LLM\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-type-not-allowed"))
                .andExpect(jsonPath("$.reason").value("COURSE_AI_DISABLED"))
                .andExpect(jsonPath("$.params.reason").value("COURSE_AI_DISABLED"))
                .andExpect(jsonPath("$.params.category").value("LLM"));
    }

    @Test
    void openingLlmAttemptRejectedWhenCoursesServiceIsDown() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(true);
        versions.saveAndFlush(current);
        when(courseAiClient.isAiEnabled(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false); // fails closed
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"LLM\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("COURSE_AI_DISABLED"));
    }

    @Test
    void openingNormalAttemptPassesLlmAllowedTrueWhenBothVersionAndCourseAllowAi() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(true);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(courseAiClient.isAiEnabled(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isCreated());

        ArgumentCaptor<AttemptProvisioningContext> captured =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captured.capture());
        assertThat(captured.getValue().llmAllowed()).isTrue();
        assertThat(captured.getValue().aiPolicy()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(attempts.findAll()).singleElement().satisfies(opened -> {
            assertThat(opened.getNodeAiPolicy()).isNull();
            assertThat(opened.getAiPolicy()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        });
    }

    @Test
    void openingNormalAttemptPassesLlmAllowedFalseWhenCourseHasAiDisabled() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(true);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(courseAiClient.isAiEnabled(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isCreated());

        ArgumentCaptor<AttemptProvisioningContext> captured =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captured.capture());
        assertThat(captured.getValue().llmAllowed()).isFalse();
        assertThat(captured.getValue().aiPolicy()).isEqualTo(AiPolicy.NONE);
        assertThat(attempts.findAll()).singleElement().satisfies(opened -> {
            assertThat(opened.getNodeAiPolicy()).isNull();
            assertThat(opened.getAiPolicy()).isEqualTo(AiPolicy.NONE);
        });
    }

    @Test
    void openingNormalAttemptPassesLlmAllowedFalseWhenCoursesIsDown() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        current.setLlmAllowed(true);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(courseAiClient.isAiEnabled(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false); // fails closed
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isCreated());

        ArgumentCaptor<AttemptProvisioningContext> captured =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provision(captured.capture());
        assertThat(captured.getValue().llmAllowed()).isFalse();
        assertThat(captured.getValue().aiPolicy()).isEqualTo(AiPolicy.NONE);
        assertThat(attempts.findAll()).singleElement().satisfies(opened -> {
            assertThat(opened.getNodeAiPolicy()).isNull();
            assertThat(opened.getAiPolicy()).isEqualTo(AiPolicy.NONE);
        });
    }

    @Test
    void studentSentMandatoryFlagLosesAgainstTheRoadmapGateValue() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenReturn(new AttemptEligibility(true, null, false));
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\",\"is_mandatory\":true}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isCreated());

        AttemptEntity opened = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.STARTED).orElseThrow();
        assertThat(opened.getIsMandatory()).isFalse();
    }

    @Test
    void lifeAtStakeEvaluatesCategoryRulesAndIncompleteAttempts() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);

        AttemptEntity recovery = attempt(
                current, UUID.randomUUID(), AttemptStatus.PROVISIONING, ChallengeCategory.RECOVERY, null);
        assertThat(transactions.lifeAtStake(recovery)).isFalse();

        AttemptEntity llm = attempt(
                current, UUID.randomUUID(), AttemptStatus.PROVISIONING, ChallengeCategory.LLM, null);
        assertThat(transactions.lifeAtStake(llm)).isFalse();

        AttemptEntity firstAttempt = attempt(
                current, UUID.randomUUID(), AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);
        assertThat(transactions.lifeAtStake(firstAttempt)).isFalse();

        AttemptEntity lastAttempt = attempt(
                current, UUID.randomUUID(), AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 2);
        assertThat(transactions.lifeAtStake(lastAttempt)).isTrue();

        AttemptEntity nullCategoryLastAttempt = attempt(
                current, UUID.randomUUID(), AttemptStatus.PROVISIONING, null, 2);
        assertThat(transactions.lifeAtStake(nullCategoryLastAttempt)).isTrue();

        AttemptEntity examLastAttempt = attempt(
                current, UUID.randomUUID(), AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 2, true);
        assertThat(transactions.lifeAtStake(examLastAttempt)).isFalse();

        AttemptEntity missingNumber = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL).challengeVersionId(current.getId()).build();
        assertThat(transactions.lifeAtStake(missingNumber)).isFalse();

        AttemptEntity missingVersion = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL).attemptNumber(2).build();
        assertThat(transactions.lifeAtStake(missingVersion)).isFalse();
    }

    @Test
    void draftChallengeIsUnavailableForOpening() {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(STUDENT)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.DRAFT).createdBy(STUDENT)
                .createdAt(CREATED_AT.minusDays(1)).build());

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(ChallengeUnavailableException.class);
    }

    @Test
    void unconfirmedPracticalContentRefusesOpeningWithConflictProblem() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/practical-content-not-ready"))
                .andExpect(jsonPath("$.detail").value("The request conflicts with the current resource state."));
    }

    @Test
    void unconfirmedTheoreticalContentRefusesOpeningWithConflictProblem() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 1);
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/theoretical-content-not-ready"))
                .andExpect(jsonPath("$.detail").value("The request conflicts with the current resource state."));

        assertThat(attempts.count()).isZero();
        assertThat(receipts.findById(current.getChallengeId())).isEmpty();
    }

    @Test
    void theoreticalProvisioningContentNotReadyLeavesProvisioningAttemptResumedWithSameIdentity() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        UUID challengeId = current.getChallengeId();
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);
        AtomicInteger provisions = new AtomicInteger();
        doAnswer(invocation -> {
            assertNoActiveTransaction();
            if (provisions.getAndIncrement() == 0) {
                throw new TheoreticalAttemptProvisioningException("THEORETICAL_CONTENT_NOT_READY",
                        HttpStatus.CONFLICT, "Tema 04 has no content for this challenge");
            }
            return null;
        }).when(operations).provision(any());
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(challengeId, body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/theoretical-content-not-ready"))
                .andExpect(jsonPath("$.detail").value("The request conflicts with the current resource state."));

        AttemptEntity pending = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE, AttemptStatus.PROVISIONING).orElseThrow();
        assertThat(pending.getStartedAt()).isNull();

        AttemptResponse resumed = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId,
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(resumed.attemptId()).isEqualTo(pending.getId());
        assertThat(resumed.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE)).isEqualTo(1);
        assertThat(provisions).hasValue(2);
    }

    @Test
    void theoreticalAttemptFailsClearWhenT04UnavailableDuringContentCheck() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        when(operations.theoreticalContentExists(any(), any()))
                .thenThrow(new TheoreticalAttemptProvisioningException(
                        "THEORETICAL_ATTEMPT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Tema 04 content confirmation is unavailable"));
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"))
                .andExpect(jsonPath("$.detail").value("A required service is temporarily unavailable."));

        assertThat(attempts.count()).isZero();
    }

    @Test
    void theoreticalAttemptFailsClearWhenT04UnavailableDuringProvisioning() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);
        doThrow(new TheoreticalAttemptProvisioningException(
                "THEORETICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE,
                "Tema 04 attempt opening is unavailable"))
                .when(operations).provision(any());
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"))
                .andExpect(jsonPath("$.detail").value("A required service is temporarily unavailable."));

        AttemptEntity pending = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.PROVISIONING).orElseThrow();
        assertThat(pending.getStartedAt()).isNull();
        assertThat(attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, current.getChallengeId(), COURSE, AttemptStatus.STARTED)).isEmpty();
    }

    @Test
    void degradedModeAllowsPracticalAttemptsWhenT04IsDown() throws Exception {
        when(operations.theoreticalContentExists(any(), any()))
                .thenThrow(new TheoreticalAttemptProvisioningException(
                        "THEORETICAL_ATTEMPT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Tema 04 content check down"));
        doAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            if (context.challengeType() == ChallengeType.THEORETICAL) {
                throw new TheoreticalAttemptProvisioningException(
                        "THEORETICAL_ATTEMPT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Tema 04 provisioning down");
            }
            return null;
        }).when(operations).provision(any());

        ChallengeVersionEntity practical = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                practical.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(practical.getChallengeId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attempt_id").isNotEmpty())
                .andExpect(jsonPath("$.challenge_version_id").value(practical.getId().toString()))
                .andExpect(jsonPath("$.course_id").value(COURSE.toString()))
                .andExpect(jsonPath("$.status").value("STARTED"))
                .andExpect(jsonPath("$.started_at").isNotEmpty());

        AttemptEntity started = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                STUDENT, practical.getChallengeId(), COURSE, AttemptStatus.STARTED).orElseThrow();
        assertThat(started.getStartedAt()).isNotNull();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void challengeBeforeItsOpeningDateIsNoLongerRefusedByTheEngine() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        ChallengeEntity challenge = challenges.findById(current.getChallengeId()).orElseThrow();
        challenge.setOpensAt(LocalDateTime.now().plusDays(3).withNano(0));
        challenges.saveAndFlush(challenge);

        // The Roadmap node window owns the dates now: the challenge value reaches no guard.
        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challenge.getId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challenge.getId(), COURSE)).isZero();
    }

    @Test
    void aClosedRoadmapWindowAnswersConflictWithAStableType() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        ChallengeEntity challenge = challenges.findById(current.getChallengeId()).orElseThrow();
        Instant now = Instant.now();
        when(operations.availabilityWindow(any(), any(), any())).thenReturn(
                new AttemptAvailabilityWindow(now.minusSeconds(3600), now.minusSeconds(60)));
        String body = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(challenge.getId(), body, STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ENGINE_INVALID_ATTEMPT_TIMING"));
    }

    @Test
    void challengeWhoseOpeningDatePassedIsNotRefusedByTheGate() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        ChallengeEntity challenge = challenges.findById(current.getChallengeId()).orElseThrow();
        challenge.setOpensAt(LocalDateTime.now().minusMinutes(1));
        challenges.saveAndFlush(challenge);

        // Anything but the opening gate may still refuse: here the content is not confirmed.
        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challenge.getId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(PracticalAttemptProvisioningException.class);
    }

    @Test
    void archivedChallengeBlocksNewAttemptOpening() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        ChallengeEntity challenge = challenges.findById(current.getChallengeId()).orElseThrow();
        challenge.setArchivedAt(CREATED_AT.plusDays(1));
        challenges.saveAndFlush(challenge);

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challenge.getId(),
                request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(ChallengeUnavailableException.class);

        assertThat(attempts.countByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challenge.getId(), COURSE)).isZero();
        verify(operations, never()).checkEligibility(any(), any(), any());
        verify(operations, never()).reserve(any());
    }

    @Test
    void activationRejectsAttemptsNotInProvisioningState() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        AttemptEntity completed = attempt(current, COURSE, AttemptStatus.COMPLETED, ChallengeCategory.NORMAL, 1);

        assertThatThrownBy(() -> transactions.activate(
                completed.getId(), ChallengeType.THEORETICAL, List.of(), null))
                .isInstanceOfSatisfying(TheoreticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("THEORETICAL_ATTEMPT_STATE_CONFLICT");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });

        assertThatThrownBy(() -> transactions.activate(
                completed.getId(), ChallengeType.PRACTICAL, List.of(), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_STATE_CONFLICT");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
    }

    @Test
    void activationAndChallengeTypeFailOnNonexistentEntities() {
        UUID unknownAttempt = UUID.randomUUID();
        UUID unknownChallenge = UUID.randomUUID();

        assertThatThrownBy(() -> transactions.activate(
                unknownAttempt, ChallengeType.PRACTICAL, List.of(), null))
                .isInstanceOf(AttemptNotFoundException.class);

        assertThatThrownBy(() -> transactions.challengeType(unknownChallenge))
                .isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    void saveProvisioningReturnsExistingActiveAttemptWhenAlreadyPresent() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        AttemptEntity existing = attempt(current, COURSE, AttemptStatus.STARTED, ChallengeCategory.NORMAL, 1);

        AttemptEntity returned = provision(
                STUDENT, current.getChallengeId(), COURSE, NODE, ChallengeCategory.NORMAL, captured());

        assertThat(returned.getId()).isEqualTo(existing.getId());
    }

    @Test
    void theDeclinedChoiceIsStoredInTheSameInsertAsTheAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));

        AttemptEntity created = transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, NODE),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(), OpeningOverrides.NONE, true);

        assertThat(created.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(created.getReservationConfirmedAt()).as("nothing reserved yet").isNull();
        assertThat(jdbc.queryForObject("SELECT items_declined FROM attempt WHERE id = ?", Boolean.class,
                created.getId())).isTrue();
    }

    @Test
    void anAttemptOpenedWithItemsIsStoredWithItsItems() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));

        AttemptEntity created = provision(
                STUDENT, current.getChallengeId(), COURSE, NODE, ChallengeCategory.NORMAL, captured());

        assertThat(jdbc.queryForObject("SELECT items_declined FROM attempt WHERE id = ?", Boolean.class,
                created.getId())).isFalse();
    }

    @Test
    void aDecliningOpeningNeverRewritesTheChoiceOfAnAttemptThatIsAlreadyActive() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        AttemptEntity existing = attempt(current, COURSE, AttemptStatus.PROVISIONING, ChallengeCategory.NORMAL, 1);

        AttemptEntity returned = transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, NODE),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(), OpeningOverrides.NONE, true);

        assertThat(returned.getId()).isEqualTo(existing.getId());
        assertThat(jdbc.queryForObject("SELECT items_declined FROM attempt WHERE id = ?", Boolean.class,
                existing.getId())).as("the opening that chose items keeps them").isFalse();
    }

    @Test
    void anOpeningWithoutNodeIsRefusedBeforeAnyInsert() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 1);

        assertThatThrownBy(() -> transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, null),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(), OpeningOverrides.NONE, true))
                .isInstanceOf(ValidationException.class);
        assertThat(attempts.findAll()).isEmpty();
    }

    @Test
    void nodeTimeLimitOverridesTheVersionAndFreezesTheDeadline() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        current.setTimeLimitMinutes(90);
        versions.saveAndFlush(current);
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null, null, null,
                            new NodeCustomParameters(30, null, null, false));
                });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.expiresAt()).isNotNull();
        assertThat(response.expiresAt()).isBefore(response.startedAt().plusMinutes(30));
        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getNodeTimeLimitMinutes()).isEqualTo(30);
        assertThat(stored.getNodeExamMode()).isFalse();
    }

    @Test
    void nodeRetryBudgetOverridesTheVersionBudget() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null, null, null,
                            new NodeCustomParameters(null, 0, null, false));
                });
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return new ReservationOutcome(context.lifeAtStake() ? holdFor(context.attemptId()) : null, List.of());
        });

        AttemptResponse first = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));
        complete(first.attemptId());
        AttemptResponse second = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(first.attemptId()).orElseThrow();
        assertThat(stored.getNodeAllowedRetries()).isZero();
        assertThat(stored.getEffectiveRetries()).isZero();
        AttemptEntity paid = attempts.findById(second.attemptId()).orElseThrow();
        assertThat(paid.getAttemptNumber()).isEqualTo(2);
        assertThat(paid.getLifeHoldId()).isEqualTo(holdFor(second.attemptId()));
    }

    @Test
    void nodeItemListReplacesTheVersionRulesInTheReservation() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null, null, null,
                            new NodeCustomParameters(null, null, List.of("SHIELD"), false));
                });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        ArgumentCaptor<AttemptProvisioningContext> context =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        ItemReservationPolicy policy = context.getValue().itemReservationPolicy();
        assertThat(policy.itemsAllowed()).isTrue();
        assertThat(policy.allowedEffects()).containsExactly("SHIELD");
        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getNodeAllowedItemTypes()).isEqualTo("SHIELD");
    }

    @Test
    void explicitNodeEnableOverridesAVersionWithItemsOff() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        current.setItemsAllowed(false);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> new AttemptEligibility(true, null, null, null,
                        new NodeCustomParameters(null, null, List.of("SHIELD", "BOOST_XP"), false,
                                null, null, null, true)));

        service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        ArgumentCaptor<AttemptProvisioningContext> context =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        ItemReservationPolicy policy = context.getValue().itemReservationPolicy();
        assertThat(policy.itemsAllowed()).isTrue();
        assertThat(policy.allowedEffects()).containsExactly("SHIELD", "BOOST_XP");
        assertThat(policy.maxItemsPerAttempt()).isEqualTo(3);
    }

    @Test
    void examNodeNeverTakesTheExplicitItemEnable() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        current.setItemsAllowed(false);
        versions.saveAndFlush(current);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> new AttemptEligibility(true, null, null, null,
                        new NodeCustomParameters(null, null, List.of("SHIELD"), true, null, null, null, true)));

        service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        ArgumentCaptor<AttemptProvisioningContext> context =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        assertThat(context.getValue().itemReservationPolicy().itemsAllowed()).isFalse();
    }

    @Test
    void emptyNodeItemListForbidsEveryItemInTheReservation() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null, null, null,
                            new NodeCustomParameters(null, null, List.of(), false));
                });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        ArgumentCaptor<AttemptProvisioningContext> context =
                ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        ItemReservationPolicy policy = context.getValue().itemReservationPolicy();
        assertThat(policy.itemsAllowed()).isFalse();
        assertThat(policy.allowedEffects()).isEmpty();
        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getNodeAllowedItemTypes()).isEmpty();
    }

    @Test
    void examNodeParameterIsFrozenOnTheAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null, null, null,
                            new NodeCustomParameters(null, null, null, true));
                });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getNodeExamMode()).isTrue();
        assertThat(stored.getStatus()).isEqualTo(AttemptStatus.STARTED);
    }

    // --- Issue #407: reserved items in the response and starting without items -----------------

    @Test
    void startingWithoutItemsAsksAccountingForNoItemsAndFreezesTheChoice() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), UUID.randomUUID(), CREATED_AT));

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                new AttemptStartRequest(COURSE, NODE, AttemptType.NORMAL, null, false));

        ArgumentCaptor<AttemptProvisioningContext> context = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        assertThat(context.getValue().itemReservationPolicy().itemsAllowed()).isFalse();
        assertThat(response.reservedItems()).isEmpty();
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getItemsDeclined()).isTrue();
    }

    @Test
    void startingWithItemsReturnsWhatAccountingReserved() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        UUID shield = UUID.randomUUID();
        UUID boost = UUID.randomUUID();
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null,
                List.of(sampleReservation(shield, "ABSORB_FAILURE"), sampleReservation(boost, "BOOST_XP"))));

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                new AttemptStartRequest(COURSE, NODE, AttemptType.NORMAL, null, true));

        assertThat(response.reservedItems()).extracting(ReservedItemResponse::itemInstanceId, ReservedItemResponse::itemEffect)
                .containsExactly(tuple(shield, "ABSORB_FAILURE"), tuple(boost, "BOOST_XP"));
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getItemsDeclined()).isFalse();
    }

    @Test
    void withoutTheFieldTheItemRulesStayAsBefore() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), UUID.randomUUID(), CREATED_AT));

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        ArgumentCaptor<AttemptProvisioningContext> context = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).reserve(context.capture());
        assertThat(context.getValue().itemReservationPolicy().itemsAllowed()).isTrue();
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getItemsDeclined()).isFalse();
    }

    @Test
    void resumingKeepsTheItemsTheAttemptWasOpenedWith() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        UUID shield = UUID.randomUUID();
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null,
                List.of(new ReservedItem(shield, "ABSORB_FAILURE"))));
        AttemptResponse opened = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                new AttemptStartRequest(COURSE, NODE, AttemptType.NORMAL, null, true));

        AttemptResponse resumed = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, current.getChallengeId(),
                new AttemptStartRequest(COURSE, NODE, AttemptType.NORMAL, null, false));

        assertThat(resumed.attemptId()).isEqualTo(opened.attemptId());
        assertThat(resumed.reservedItems()).extracting(ReservedItemResponse::itemInstanceId).containsExactly(shield);
        assertThat(attempts.findById(opened.attemptId()).orElseThrow().getItemsDeclined()).isFalse();
        verify(operations, times(1)).reserve(any());
    }

    @Test
    void startRouteReadsUseItemsAndAnswersReservedItemsInSnakeCase() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        UUID shield = UUID.randomUUID();
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return context.itemReservationPolicy().itemsAllowed()
                    ? new ReservationOutcome(null, List.of(new ReservedItem(shield, "ABSORB_FAILURE")))
                    : new ReservationOutcome(null, List.of());
        });
        String withItems = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(studentPost(current.getChallengeId(), withItems, STUDENT, "STUDENT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reserved_items[0].item_instance_id").value(shield.toString()))
                .andExpect(jsonPath("$.reserved_items[0].item_effect").value("ABSORB_FAILURE"))
                .andExpect(jsonPath("$.reservedItems").doesNotExist());
    }

    @Test
    void startRouteWithUseItemsFalseAnswersNoReservedItems() throws Exception {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.reserve(any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0);
            return context.itemReservationPolicy().itemsAllowed()
                    ? new ReservationOutcome(null, List.of(new ReservedItem(UUID.randomUUID(), "ABSORB_FAILURE")))
                    : new ReservationOutcome(null, List.of());
        });
        String withoutItems = "{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                + "\",\"attempt_type\":\"NORMAL\",\"use_items\":false}";

        http.perform(studentPost(current.getChallengeId(), withoutItems, STUDENT, "STUDENT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reserved_items").isArray())
                .andExpect(jsonPath("$.reserved_items").isEmpty());
    }

    @Test
    void difficultyNodeParameterIsFrozenOnTheAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 2);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        when(operations.checkEligibility(STUDENT, COURSE, NODE))
                .thenAnswer(invocation -> {
                    assertNoActiveTransaction();
                    return new AttemptEligibility(true, null, null, null,
                            new NodeCustomParameters(null, null, null, false, "hard"));
                });

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(),
                request(COURSE, NODE, AttemptType.NORMAL));

        AttemptEntity stored = attempts.findById(response.attemptId()).orElseThrow();
        assertThat(stored.getNodeDifficulty()).isEqualTo("hard");
        assertThat(stored.getStatus()).isEqualTo(AttemptStatus.STARTED);
    }

    private Object openConcurrently(UUID challengeId) {
        try {
            return service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION, challengeId, request(COURSE, NODE, AttemptType.NORMAL));
        } catch (ActiveAttemptExistsException conflict) {
            return conflict;
        }
    }

    private ChallengeVersionEntity challenge(ChallengeType type, int number, int retries) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(STUDENT).type(type)
                .status(ChallengeStatus.PUBLISHED).currentVersion(number).createdBy(STUDENT)
                .createdAt(CREATED_AT.minusDays(1)).build());
        return version(challengeId, number, retries);
    }

    private ChallengeVersionEntity version(UUID challengeId, int number, int retries) {
        return versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .versionNumber(number).title("Attempt opening").difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(true).retries(retries).approvalThreshold(60).createdBy(STUDENT)
                .createdAt(CREATED_AT.minusDays(1)).build());
    }

    private AttemptEntity attempt(ChallengeVersionEntity version, UUID courseId, AttemptStatus status,
            ChallengeCategory category, Integer number) {
        return attempt(version, courseId, status, category, number, false);
    }

    private AttemptEntity attempt(ChallengeVersionEntity version, UUID courseId, AttemptStatus status,
            ChallengeCategory category, Integer number, boolean isExam) {
        LocalDateTime startedAt = status == AttemptStatus.PROVISIONING ? null : CREATED_AT.minusHours(1);
        return attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).studentId(STUDENT)
                .challengeId(version.getChallengeId()).challengeVersionId(version.getId()).courseId(courseId)
                .nodeId(NODE).category(category).attemptNumber(number).status(status).startedAt(startedAt)
                .isExam(isExam)
                .effectiveRetries(version.getRetries())
                .completedAt(status == AttemptStatus.COMPLETED ? CREATED_AT : null).createdBy(STUDENT)
                .createdAt(CREATED_AT.minusHours(1)).build());
    }

    private static String holdFor(UUID attemptId) {
        return new UUID(attemptId.getLeastSignificantBits(), attemptId.getMostSignificantBits()).toString();
    }

    private void complete(UUID attemptId) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCompletedAt(CREATED_AT);
        attempts.saveAndFlush(attempt);
    }

    private void approve(UUID attemptId) {
        complete(attemptId);
        jdbc.update("INSERT INTO attempt_result (id, attempt_id, status, score, idempotency_key, created_by) "
                        + "VALUES (?, ?, 'PASSED', 80.00, ?, ?)",
                UUID.randomUUID(), attemptId, attemptId.toString(), STUDENT);
    }

    private AttemptStartRequest request(UUID courseId, UUID nodeId, AttemptType type) {
        return new AttemptStartRequest(courseId, nodeId, type);
    }

    private AttemptStartRequest request(UUID courseId, UUID nodeId, AttemptType type, Boolean isMandatory) {
        return new AttemptStartRequest(courseId, nodeId, type, isMandatory);
    }

    private MockHttpServletRequestBuilder studentPost(
            UUID challengeId, String body, UUID userId, String roles) {
        return post(OPEN_ROUTE.formatted(challengeId)).contentType(MediaType.APPLICATION_JSON).content(body)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, roles)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private CourseParameters rewardParameters() {
        return new CourseParameters(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30),
                15, 20, 3,
                Map.of("mandatory", 100, "optional", 50),
                Map.of("PAR-01", 2, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
                0L, null, null);
    }

    private static RewardSnapshotCapture.CapturedParameters captured() {
        return captured(3);
    }

    private static RewardSnapshotCapture.CapturedParameters captured(int maxRetries) {
        return new RewardSnapshotCapture.CapturedParameters(AttemptParameterFixtures.rewardSnapshot(), maxRetries);
    }

    private void assertNoActiveTransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured) {
        return provision(studentId, challengeId, courseId, nodeId, category, captured, OpeningOverrides.NONE);
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured, OpeningOverrides overrides) {
        return transactions.saveProvisioning(new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(category, false), captured, overrides, false);
    }

    @Test
    void studentExceptionOpensAfterTheCohortWindowAndTheVersionDueDateClosed() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        current.setTimeLimitMinutes(null);
        current.setDueDate(LocalDateTime.now().minusDays(1));
        versions.saveAndFlush(current);
        Instant now = Instant.now();
        Instant exceptionUntil = now.plus(Duration.ofDays(2)).truncatedTo(ChronoUnit.MICROS);
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);
        when(operations.availabilityWindow(any(), any(), any())).thenReturn(
                new AttemptAvailabilityWindow(now.minus(Duration.ofDays(3)), now.minus(Duration.ofDays(1))));
        when(operations.checkEligibility(STUDENT, COURSE, NODE)).thenReturn(new AttemptEligibility(
                true, null, null, null, null, null, false, null, null, null, exceptionUntil));

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));

        LocalDateTime closes = LocalDateTime.ofInstant(exceptionUntil, ZoneId.systemDefault());
        assertThat(response.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(response.expiresAt()).as("the student's closing replaces the due date").isEqualTo(closes);
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getEffectiveClosesAt()).isEqualTo(closes);
    }

    @Test
    void withoutAStudentExceptionTheClosedCohortWindowStillRefusesTheOpening() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        Instant now = Instant.now();
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);
        when(operations.availabilityWindow(any(), any(), any())).thenReturn(
                new AttemptAvailabilityWindow(now.minus(Duration.ofDays(3)), now.minus(Duration.ofDays(1))));

        assertThatThrownBy(() -> service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL)))
                .isInstanceOf(AttemptOutsideWindowException.class);
    }

    @Test
    void withoutAStudentExceptionTheVersionDueDateStillCapsTheAttempt() {
        ChallengeVersionEntity current = challenge(ChallengeType.THEORETICAL, 1, 2);
        current.setTimeLimitMinutes(null);
        LocalDateTime dueDate = LocalDateTime.now().plusDays(1).truncatedTo(ChronoUnit.SECONDS);
        current.setDueDate(dueDate);
        versions.saveAndFlush(current);
        when(operations.theoreticalContentExists(any(), any())).thenReturn(true);

        AttemptResponse response = service.start(STUDENT, TestOrganizations.TEST_ORGANIZATION,
                current.getChallengeId(), request(COURSE, NODE, AttemptType.NORMAL));

        assertThat(response.expiresAt()).isEqualTo(dueDate);
        assertThat(attempts.findById(response.attemptId()).orElseThrow().getEffectiveClosesAt()).isNull();
    }

    @Test
    void studentExceptionRetriesTravelThroughTheGateAndStayCappedByTheCohortCeiling() {
        ChallengeVersionEntity current = challenge(ChallengeType.PRACTICAL, 1, 3);
        receipts.saveAndFlush(new PracticalContentReceiptEntity(
                current.getChallengeId(), UUID.randomUUID(), CREATED_AT));
        Instant until = Instant.now().plus(Duration.ofDays(2)).truncatedTo(ChronoUnit.MICROS);
        OpeningOverrides overrides = new AttemptEligibility(true, null, null, null,
                new NodeCustomParameters(null, 3, null, false), null, false, null, null, null, until).overrides();

        AttemptEntity first = transactions.saveProvisioning(
                new AttemptTarget(STUDENT, current.getChallengeId(), COURSE, NODE),
                new AttemptOpeningKind(ChallengeCategory.NORMAL, false), captured(1), overrides, false);

        assertThat(first.getEffectiveRetries())
                .as("the exception asks for 3 extra retries, but the cohort PAR-13 ceiling caps them")
                .isEqualTo(1);
        assertThat(first.getEffectiveClosesAt()).isEqualTo(LocalDateTime.ofInstant(until, ZoneId.systemDefault()));
    }

}
