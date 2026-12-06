package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationPublication;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

/** Attempt history exposes recorded Accounting rejections without touching academic state. */
@AutoConfigureMockMvc
@SpringBootTest(classes = {ProgressWebFixture.class, AttemptHistoryRejectionVisibilityTest.Slice.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptHistoryRejectionVisibilityTest {
    private static final UUID STUDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER_STUDENT = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID PROFESSOR = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID AUTHOR = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant RECEIVED_AT = Instant.parse("2026-10-04T15:20:03Z");
    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptHistoryRejectionVisibilityTest.class);

    @Autowired MockMvc http;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationRejectionRepository rejections;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired AccountingRejectionRecorder recorder;
    @Autowired AccountingSettlementRecorder settlements;
    @MockitoBean CourseAccessClient courses;
    @MockitoBean CourseParametersProvider parameters;
    // The settlement recorder republishes pending rectifications; none exist in these scenarios.
    @MockitoBean RectificationPublication rectificationPublication;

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
        jdbc.execute("TRUNCATE attempt_liquidation_confirmation, attempt_liquidation_rejection, outbox_event, "
                + "challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
        reset(courses);
        // Enrollment is enforced by default; these students belong to their course.
        when(courses.belongsToStudent(any(), any(), any())).thenReturn(true);
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
    }

    @Test
    void historyWithoutRejectionKeepsAcademicFieldsAndNullRejection() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.COMPLETED, null);
        result(attempt, AcademicResultStatus.PASSED, "86.00");

        http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].attempt_id").value(attempt.getId().toString()))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].score").value(86.00))
                .andExpect(jsonPath("$[0].verdict").value("PASSED"))
                .andExpect(jsonPath("$[0].closure_reason").value((Object) null))
                .andExpect(jsonPath("$[0].accounting_rejection").value((Object) null))
                .andExpect(jsonPath("$[0].accounting_settlement").value((Object) null))
                .andExpect(jsonPath("$[0].workspace_preparation_error").doesNotExist())
                .andExpect(jsonPath("$[0].workspace_preparation_failed_at").doesNotExist())
                .andExpect(jsonPath("$[0].workspacePreparationError").doesNotExist())
                .andExpect(jsonPath("$[0].workspacePreparationFailedAt").doesNotExist());
    }

    @Test
    void historyExposesPracticalWorkspacePreparationFailureWithExactWireNames() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL);
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.STARTED, null);
        attempt.setWorkspacePreparationError("PRACTICAL_ATTEMPT_UNAVAILABLE");
        attempt.setWorkspacePreparationFailedAt(BASE_TIME);
        attempts.saveAndFlush(attempt);

        MvcResult response = http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].workspace_preparation_error")
                        .value("PRACTICAL_ATTEMPT_UNAVAILABLE"))
                .andExpect(jsonPath("$[0].workspace_preparation_failed_at").exists())
                .andExpect(jsonPath("$[0].workspacePreparationError").doesNotExist())
                .andExpect(jsonPath("$[0].workspacePreparationFailedAt").doesNotExist())
                .andExpect(jsonPath("$[0].status").value("STARTED"))
                .andExpect(jsonPath("$[0].closure_reason").value((Object) null))
                .andReturn();

        List<AttemptDetailResponse> history = List.of(objectMapper.readValue(
                response.getResponse().getContentAsString(), AttemptDetailResponse[].class));
        assertThat(history.get(0).workspacePreparationError()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
        assertThat(history.get(0).workspacePreparationFailedAt()).isEqualTo(BASE_TIME);
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.STARTED);
    }

    @Test
    void rejectedCompletionExposesIncidentWithoutChangingAcademicState() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.COMPLETED, null);
        result(attempt, AcademicResultStatus.PASSED, "86.00");
        UUID closureId = closure(attempt, "CHALLENGE_COMPLETED");
        UUID rejectionId = UUID.randomUUID();
        reject(rejectionId, closureId, attempt.getId(), "INVALID_PAYLOAD", "[\"resources\"]", RECEIVED_AT);

        MvcResult completed = http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].score").value(86.00))
                .andExpect(jsonPath("$[0].verdict").value("PASSED"))
                .andExpect(jsonPath("$[0].accounting_rejection.event_id").value(rejectionId.toString()))
                .andExpect(jsonPath("$[0].accounting_rejection.closure_event_id").value(closureId.toString()))
                .andExpect(jsonPath("$[0].accounting_rejection.reason").value("INVALID_PAYLOAD"))
                .andExpect(jsonPath("$[0].accounting_rejection.invalid_fields[0]").value("resources"))
                .andExpect(jsonPath("$[0].accounting_rejection.received_at").exists())
                .andReturn();

        List<AttemptDetailResponse> history = List.of(objectMapper.readValue(
                completed.getResponse().getContentAsString(), AttemptDetailResponse[].class));
        assertThat(history).hasSize(1);
        assertThat(history.get(0).accountingRejection().receivedAt()).isEqualTo(RECEIVED_AT);
        assertThat(history.get(0).accountingRejection().invalidFields()).containsExactly("resources");
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.COMPLETED);
    }

    @Test
    void rejectedAbortExposesIncidentAlongsideClosureReason() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.FAILED, "CANCELLED");
        UUID closureId = closure(attempt, "CHALLENGE_ABORTED");
        UUID rejectionId = UUID.randomUUID();
        reject(rejectionId, closureId, attempt.getId(), "ACCOUNT_NOT_FOUND", null, RECEIVED_AT);

        http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("FAILED"))
                .andExpect(jsonPath("$[0].closure_reason").value("CANCELLED"))
                .andExpect(jsonPath("$[0].score").value((Object) null))
                .andExpect(jsonPath("$[0].verdict").value((Object) null))
                .andExpect(jsonPath("$[0].accounting_rejection.event_id").value(rejectionId.toString()))
                .andExpect(jsonPath("$[0].accounting_rejection.closure_event_id").value(closureId.toString()))
                .andExpect(jsonPath("$[0].accounting_rejection.reason").value("ACCOUNT_NOT_FOUND"))
                .andExpect(jsonPath("$[0].accounting_rejection.invalid_fields").value((Object) null))
                .andExpect(jsonPath("$[0].accounting_rejection.received_at").exists());
    }

    @Test
    void mixedHistoryAttachesRejectionsPerAttemptInOneRead() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity rejected = attempt(challengeId, 1, AttemptStatus.COMPLETED, null);
        result(rejected, AcademicResultStatus.PASSED, "80.00");
        UUID closureId = closure(rejected, "CHALLENGE_COMPLETED");
        UUID rejectionId = UUID.randomUUID();
        reject(rejectionId, closureId, rejected.getId(), "ACCOUNT_INACTIVE", null, RECEIVED_AT);
        AttemptEntity plain = attempt(challengeId, 2, AttemptStatus.COMPLETED, null);
        result(plain, AcademicResultStatus.FAILED, "35.00");

        http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].accounting_rejection.reason").value("ACCOUNT_INACTIVE"))
                .andExpect(jsonPath("$[1].accounting_rejection").value((Object) null))
                .andExpect(jsonPath("$[1].verdict").value("FAILED"));
    }

    @Test
    void duplicateDeliveryOfSameRejectionExposesASingleIncident() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.COMPLETED, null);
        result(attempt, AcademicResultStatus.PASSED, "80.00");
        UUID closureId = closure(attempt, "CHALLENGE_COMPLETED");
        UUID rejectionId = UUID.randomUUID();

        recorder.record(rejectionId, closureId, attempt.getId(), STUDENT, COURSE, "ACCOUNT_INACTIVE", null);
        recorder.record(rejectionId, closureId, attempt.getId(), STUDENT, COURSE, "ACCOUNT_INACTIVE", null);

        assertThat(rejections.findAll()).hasSize(1);
        http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accounting_rejection.event_id").value(rejectionId.toString()))
                .andExpect(jsonPath("$[0].accounting_rejection.reason").value("ACCOUNT_INACTIVE"))
                .andExpect(jsonPath("$[0].verdict").value("PASSED"));
    }

    @Test
    void newestRejectionWinsWhenAnAttemptHasSeveralIncidents() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.COMPLETED, null);
        result(attempt, AcademicResultStatus.PASSED, "80.00");
        UUID closureId = closure(attempt, "CHALLENGE_COMPLETED");
        reject(UUID.randomUUID(), closureId, attempt.getId(), "ACCOUNT_NOT_FOUND", null,
                RECEIVED_AT.minusSeconds(3600));
        UUID newestRejection = UUID.randomUUID();
        reject(newestRejection, closureId, attempt.getId(), "INVALID_PAYLOAD", "[\"resources\"]", RECEIVED_AT);

        http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accounting_rejection.event_id").value(newestRejection.toString()))
                .andExpect(jsonPath("$[0].accounting_rejection.closure_event_id").value(closureId.toString()))
                .andExpect(jsonPath("$[0].accounting_rejection.reason").value("INVALID_PAYLOAD"))
                .andExpect(jsonPath("$[0].verdict").value("PASSED"));
    }

    @Test
    void confirmedCompletionExposesSettlementWithoutRejection() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.COMPLETED, null);
        result(attempt, AcademicResultStatus.PASSED, "86.00");
        UUID closureId = closure(attempt, "CHALLENGE_COMPLETED");
        UUID confirmationId = UUID.randomUUID();
        confirm(confirmationId, closureId, attempt.getId(), RECEIVED_AT);

        MvcResult completed = http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].accounting_settlement.event_id").value(confirmationId.toString()))
                .andExpect(jsonPath("$[0].accounting_settlement.closure_event_id").value(closureId.toString()))
                .andExpect(jsonPath("$[0].accounting_settlement.received_at").exists())
                .andExpect(jsonPath("$[0].accounting_rejection").value((Object) null))
                .andReturn();

        List<AttemptDetailResponse> history = List.of(objectMapper.readValue(
                completed.getResponse().getContentAsString(), AttemptDetailResponse[].class));
        assertThat(history).hasSize(1);
        assertThat(history.get(0).accountingSettlement().receivedAt()).isEqualTo(RECEIVED_AT);
        assertThat(history.get(0).accountingSettlement().closureEventId()).isEqualTo(closureId);
    }

    @Test
    void duplicateConfirmationDeliveryExposesASingleSettlement() throws Exception {
        UUID challengeId = challenge();
        AttemptEntity attempt = attempt(challengeId, 1, AttemptStatus.COMPLETED, null);
        result(attempt, AcademicResultStatus.PASSED, "80.00");
        UUID closureId = closure(attempt, "CHALLENGE_COMPLETED");
        UUID confirmationId = UUID.randomUUID();

        settlements.record(confirmationId, closureId, attempt.getId(), STUDENT, COURSE);
        settlements.record(confirmationId, closureId, attempt.getId(), STUDENT, COURSE);

        assertThat(confirmations.findAll()).hasSize(1);
        http.perform(user(historyRoute(challengeId), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accounting_settlement.event_id").value(confirmationId.toString()));
    }

    @Test
    void historyKeepsAuthorizationForStudentsProfessorsAndAnonymous() throws Exception {
        UUID challengeId = challenge();
        attempt(challengeId, 1, AttemptStatus.COMPLETED, null);

        http.perform(get("/api/engine-challenge/challenges/%s/attempts".formatted(challengeId))
                        .param("courseId", COURSE.toString()))
                .andExpect(status().isUnauthorized());

        http.perform(user(historyRoute(challengeId).param("studentId", OTHER_STUDENT.toString()),
                        STUDENT, "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        reset(courses);
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        http.perform(user(historyRoute(challengeId).param("studentId", STUDENT.toString()),
                        PROFESSOR, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        reset(courses);
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        http.perform(user(historyRoute(challengeId).param("studentId", STUDENT.toString()),
                        PROFESSOR, "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    private MockHttpServletRequestBuilder historyRoute(UUID challengeId) {
        return get("/api/engine-challenge/challenges/%s/attempts".formatted(challengeId))
                .param("courseId", COURSE.toString())
                .contentType(MediaType.APPLICATION_JSON);
    }

    private UUID challenge() {
        return challenge(ChallengeType.THEORETICAL);
    }

    private UUID challenge(ChallengeType type) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(AUTHOR)
                .type(type).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(AUTHOR).createdAt(BASE_TIME).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .versionNumber(1).title("Rejection visibility").difficulty(ChallengeDifficulty.MEDIUM).retries(2)
                .approvalThreshold(60).mandatory(true).createdBy(AUTHOR).createdAt(BASE_TIME).build());
        return challengeId;
    }

    private AttemptEntity attempt(UUID challengeId, int number, AttemptStatus status, String closureReason) {
        UUID attemptId = UUID.randomUUID();
        ChallengeVersionEntity version = versions
                .findByChallengeIdAndVersionNumber(challengeId, 1).orElseThrow();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).studentId(STUDENT).challengeId(challengeId)
                .challengeVersionId(version.getId()).courseId(COURSE).category(ChallengeCategory.NORMAL)
                .attemptNumber(number).status(status).closureReason(closureReason)
                .authorizationRef("authorization-" + attemptId).startedAt(BASE_TIME.minusHours(2))
                .submittedAt(BASE_TIME.minusHours(1)).completedAt(BASE_TIME.minusHours(1)).createdBy(STUDENT)
                .createdAt(BASE_TIME.minusHours(2)).build();
        return attempts.saveAndFlush(attempt);
    }

    private void result(AttemptEntity attempt, AcademicResultStatus status, String score) {
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(attempt.getId())
                .status(status).score(new BigDecimal(score)).idempotencyKey("key-" + attempt.getId())
                .createdBy(STUDENT).createdAt(BASE_TIME).build());
    }

    private UUID closure(AttemptEntity attempt, String eventType) {
        UUID closureId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(closureId).aggregateType("Attempt")
                .aggregateId(attempt.getId()).messageKey(STUDENT.toString()).eventType(eventType)
                .payload("{\"eventId\":\"" + closureId + "\"}").status(OutboxEventStatus.PENDING)
                .createdBy(STUDENT).createdAt(BASE_TIME).attemptCount(0).build());
        return closureId;
    }

    private void reject(UUID eventId, UUID closureId, UUID attemptId, String reason,
            String invalidFields, Instant receivedAt) {
        rejections.saveAndFlush(new AttemptLiquidationRejectionEntity(
                eventId, closureId, attemptId, reason, invalidFields, receivedAt));
    }

    private void confirm(UUID eventId, UUID closureId, UUID attemptId, Instant receivedAt) {
        confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                eventId, closureId, attemptId, receivedAt));
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID userId, String roles) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, roles)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ProgressWebFixture.class, ProgressConfiguration.class, AccountingRejectionRecorder.class,
            AccountingSettlementRecorder.class})
    static class Slice {
    }
}
