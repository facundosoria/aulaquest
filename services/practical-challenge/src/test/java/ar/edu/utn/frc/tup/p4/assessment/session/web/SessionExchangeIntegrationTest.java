package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionMetrics;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockChallengeEnvironmentAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockGitRemoteAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentConsentEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentConsentJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFixtures;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.Concurrently;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.support.ConsentFixture;

import io.micrometer.core.instrument.MeterRegistry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.io.InputStream;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The exchange of a pairing code for a session, end to end: the real security chain,
 * the real schema, a fixed clock and the mocked dependencies (M1 and M2 stubbed per
 * test, M3 to M6 the in-memory mocks). No test is transactional: the exchange commits
 * its own transaction and a refused one must roll the code back.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.gateway-url=https://gateway.example.test/root/",
        "app.api.public-path=/api/practical-challenge/public",
        "app.api.private-path=/api/practical-challenge",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000"})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@ExtendWith(OutputCaptureExtension.class)
class SessionExchangeIntegrationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Instant START = Instant.parse("2026-10-03T12:00:00Z");

    private static final String STUDENT = "student-1";

    /** Public SQL runner image, pinned by digest, used by the configured-deployment tests. */
    private static final String SQL_IMAGE = "ghcr.io/ramiroreyna421291/tpi-sql-desktop@sha256:"
            + "37ac58d948a1ac42fd14c88253a2fbe60f1b84f70a5b8f3acd9091b2b85b7372";

    private static final String URL = "/api/practical-challenge/public/assessment/sessions";

    private static final String ERROR_PREFIX = "https://tpi.utn.frc/errors/";

    private static final Instant ACCEPTED_AT = Instant.parse("2026-10-03T11:59:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private PairingCodeService pairingCodes;

    @Autowired
    private PairingCodeJpaRepository codeRepository;

    @Autowired
    private AssessmentConsentJpaRepository consentRepository;

    @Autowired
    private ConsentCatalog catalog;

    @Autowired
    private InMemorySessionEventSink events;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository sessionRepository;

    private Instant sessionStoreTotalDeadline(String attemptId) {
        return sessionRepository.findNewestByAttemptId(attemptId).orElseThrow().getTotalDeadlineAt();
    }

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private InlineGradingVersionJpaRepository inlineVersions;

    @MockitoBean
    private EnvironmentEligibilityPort eligibility;

    @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS)
    private AttemptDeadlinePort deadlines;

    @MockitoSpyBean
    private ChallengeEnvironmentPort environment;

    private AttemptFixture fixture;

    private DeviceKeyFixture device;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }

        @Bean
        ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider authorIdentityProvider() {
            return studentId -> ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity.of(
                    "12345678", studentId, studentId + "@example.edu", null);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(START);
        fixture = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository);
        device = new DeviceKeyFixture();
        when(eligibility.isEligible(any())).thenReturn(true);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START.plus(Duration.ofHours(2))));
    }

    @Test
    void mockModeSelectsExactlyOneMockGitRemote() {
        assertThat(context.getBeansOfType(GitRemotePort.class)).hasSize(1);
        assertThat(context.getBean(GitRemotePort.class)).isInstanceOf(MockGitRemoteAdapter.class);
    }

    private String body(String code, String installId, String consent) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] spki = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, spki, prefix.length, raw.length);
        StringBuilder json = new StringBuilder("{\"code\":\"").append(code).append("\",\"device_public_key\":\"")
                .append(java.util.Base64.getEncoder().encodeToString(spki))
                .append("\",\"app_version\":\"1.0.0\",\"os\":\"Windows 11\"");
        if (installId != null) {
            json.append(",\"install_id\":\"").append(installId).append('"');
        }
        if (consent != null) {
            json.append(",\"consent\":").append(consent);
        }
        return json.append('}').toString();
    }

    private String consent() {
        return ConsentFixture.json(catalog, ACCEPTED_AT);
    }

    private String validBody(String code) {
        return body(code, UUID.randomUUID().toString(), consent());
    }

    private String deviceSpki() {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(encoded);
    }

    private MockHttpServletRequestBuilder request(String body) {
        return post(URL).header("X-Principal-Type", "user").header("X-User-Id", STUDENT)
            .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                .header("X-User-Roles", "STUDENT").header("X-Assessment-Contract", "1.0")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private ResultActions exchange(String body) throws Exception {
        return mockMvc.perform(request(body));
    }

    private String issueCode(AttemptEntity attempt) {
        try (var identity = TestRequestIdentity.service(attempt.getOrganizationId())) {
            return pairingCodes.issue(attempt.getId(), STUDENT).code();
        }
    }

    /**
     * Creates an attempt whose answer lives in Git and pins an SQL grading version, which is what makes the
     * exchange deliver the SQL stack.
     * @return the saved attempt
     */
    private AttemptEntity createSqlGitAttempt() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        InlineGradingVersionEntity version = inlineVersions.save(InlineGradingVersionEntity.builder()
                .practicalChallengeId(attempt.getPracticalChallenge().getId())
                .templateCommitSha("a".repeat(40))
                .source("-- starter")
                .answerKey(answerKeyJson())
                .createdAt(Instant.now())
                .build());
        ReflectionTestUtils.setField(attempt, "inlineGradingVersionId", version.getId());
        ReflectionTestUtils.setField(attempt, "answerSource", AttemptAnswerSource.GIT);
        return attemptRepository.save(attempt);
    }

    private static String answerKeyJson() {
        try {
            return new ObjectMapper().writeValueAsString(SqlFixtures.key(SqlFixtures.QUERY_JOIN));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private PairingCodeEntity rowOf(String attemptId) {
        return codeRepository.findAll().stream().filter(code -> attemptId.equals(code.getAttemptId()))
                .findFirst().orElseThrow();
    }

    private String sessionIdOf(ResultActions result) throws Exception {
        String json = result.andReturn().getResponse().getContentAsString();
        return json.replaceAll(".*\"session_id\":\"([^\"]+)\".*", "$1");
    }

    private String tokenOf(ResultActions result) throws Exception {
        String json = result.andReturn().getResponse().getContentAsString();
        return json.replaceAll(".*\"session_token\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void aValidExchangeOpensASessionBoundToTheAttemptTheStudentAndTheDevice() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String installId = UUID.randomUUID().toString();

        ResultActions result = exchange(body(issueCode(attempt), installId, consent()))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.session_token").value(org.hamcrest.Matchers.startsWith("mock.assessment.")))
                .andExpect(jsonPath("$.expires_at").value("2026-10-03T12:30:00Z"))
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.attempt_deadline").value("2026-10-03T14:00:00Z"))
                .andExpect(jsonPath("$.key_id").value(device.keyId()))
                .andExpect(jsonPath("$.device_public_key").value(deviceSpki()))
                .andExpect(jsonPath("$.repo.author_login").value(STUDENT))
                .andExpect(jsonPath("$.repo.author_email").value(STUDENT + "@example.edu"))
                .andExpect(jsonPath("$.heartbeat_interval_sec").value(20))
                .andExpect(jsonPath("$.ai_policy").value("SOCRATIC_TUTOR"))
                .andExpect(jsonPath("$.stack.schema_version").value(1))
                .andExpect(jsonPath("$.limits.max_batch_bytes").value(1_048_576))
                .andExpect(jsonPath("$.limits.max_events_per_batch").value(500))
                .andExpect(jsonPath("$.limits.max_payload_bytes").value(262_144))
                .andExpect(jsonPath("$.limits.flush_grace_sec").value(600))
                .andExpect(jsonPath("$.repo.branch").value("main"));

        String sessionId = sessionIdOf(result);
        String json = result.andReturn().getResponse().getContentAsString();
        assertThat(json).contains("\"url\":\"https://gateway.example.test/root/api/practical-challenge"
                + "/assessment/git/" + sessionId + "/repo.git\"")
                .doesNotContain("https://github.com");
        Map<String, Object> row = jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(sessionId));
        assertThat(row).containsEntry("ATTEMPT_ID", attempt.getId()).containsEntry("STUDENT_ID", STUDENT)
                .containsEntry("ACTIVE_ATTEMPT_ID", attempt.getId()).containsEntry("STATE", "ACTIVE")
                .containsEntry("LIVENESS", "ONLINE").containsEntry("DEVICE_KEY_ID", device.keyId())
                .containsEntry("DEVICE_PUBLIC_KEY", deviceSpki())
                .containsEntry("INSTALL_ID", UUID.fromString(installId)).containsEntry("APP_VERSION", "1.0.0")
                .containsEntry("OS", "Windows 11").containsEntry("SCOPES", "AI,GIT,INGEST,SUBMIT");
    }

    @Test
    void anExchangeForAnAttemptWithoutLlmAllowedReturnsNoneAiPolicy() throws Exception {
        AttemptEntity attempt = fixture.createAttemptWithLlmAllowed(STUDENT, false);
        String installId = UUID.randomUUID().toString();

        exchange(body(issueCode(attempt), installId, consent()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ai_policy").value("NONE"));
    }

    @Test
    void theChallengeStackIsSnapshottedOnTheSessionWithoutChangingTheDeliveredStack() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        JsonNode expectedStack;
        try (InputStream input = getClass().getResourceAsStream(
                "/assessment/session/exchange-response-java-node.json")) {
            assertThat(input).isNotNull();
            expectedStack = MAPPER.readTree(input).get("stack");
        }

        ResultActions result = exchange(validBody(issueCode(attempt))).andExpect(status().isCreated());
        JsonNode delivered = MAPPER.readTree(result.andReturn().getResponse().getContentAsString());

        Map<String, Object> row = jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(sessionIdOf(result)));
        JsonNode snapshot = MAPPER.readTree((String) row.get("STACK_SNAPSHOT"));

        assertThat(delivered.get("stack")).isEqualTo(expectedStack);
        assertThat(delivered.get("stack").has("runner_images")).isFalse();
        assertThat(snapshot).isEqualTo(expectedStack);
    }

    @Test
    void anSqlGitAttemptWithoutARunnerImageStillExchangesAndOmitsTheField() throws Exception {
        AttemptEntity attempt = createSqlGitAttempt();

        ResultActions result = exchange(validBody(issueCode(attempt)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.exercise_kind").value("SQL"))
                .andExpect(jsonPath("$.answer_path").value("solution.sql"))
                .andExpect(jsonPath("$.stack.runner_images").doesNotExist());

        JsonNode delivered = MAPPER.readTree(result.andReturn().getResponse().getContentAsString());
        Map<String, Object> row = jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(sessionIdOf(result)));
        JsonNode snapshot = MAPPER.readTree((String) row.get("STACK_SNAPSHOT"));

        assertThat(snapshot).isEqualTo(delivered.get("stack"));
        assertThat(snapshot.has("runner_images")).isFalse();
        assertThat(snapshot.get("toolchains")).isEmpty();
    }

    @Test
    void aRawDeviceKeyStillPairsAndIsStoredAndEchoedInTheSpkiForm() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String rawBody = validBody(issueCode(attempt)).replace(deviceSpki(), device.publicKeyBase64());

        ResultActions result = exchange(rawBody).andExpect(status().isCreated())
                .andExpect(jsonPath("$.key_id").value(device.keyId()))
                .andExpect(jsonPath("$.device_public_key").value(deviceSpki()));

        Map<String, Object> row = jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(sessionIdOf(result)));
        assertThat(row).containsEntry("DEVICE_PUBLIC_KEY", deviceSpki())
                .containsEntry("DEVICE_KEY_ID", device.keyId());
    }

    @Test
    void theUsersTokenIsNotStoredOrLogged(CapturedOutput output) throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        ResultActions result = exchange(validBody(issueCode(attempt))).andExpect(status().isCreated());

        String token = tokenOf(result);
        Map<String, Object> row = jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(sessionIdOf(result)));
        assertThat(row.get("TOKEN_HASH")).isNull();
        assertThat(row.values().stream().map(String::valueOf).toList()).noneMatch(value -> value.contains(token));
        assertThat(output.getAll()).doesNotContain(token);
    }

    @Test
    void theConsentIsPersistedForTheAttempt() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        ResultActions result = exchange(validBody(issueCode(attempt))).andExpect(status().isCreated());

        List<AssessmentConsentEntity> consents = consentRepository.findByAttemptIdOrderByRecordedAtAsc(attempt.getId());
        assertThat(consents).hasSize(1);
        assertThat(consents.get(0).getConsentVersion()).isEqualTo(catalog.current().version());
        assertThat(consents.get(0).getTextHash()).isEqualTo(catalog.current().textHash());
        assertThat(consents.get(0).getAcceptedAt()).isEqualTo(ACCEPTED_AT);
        assertThat(consents.get(0).getSessionId()).isEqualTo(UUID.fromString(sessionIdOf(result)));
        assertThat(consents.get(0).getStudentId()).isEqualTo(STUDENT);
    }

    @Test
    void theEventsAreAppendedWithoutAnySecret() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String installId = UUID.randomUUID().toString();
        String code = issueCode(attempt);

        ResultActions result = exchange(body(code, installId, consent())).andExpect(status().isCreated());

        List<InMemorySessionEventSink.RecordedEvent> recorded = events.eventsOf(UUID.fromString(sessionIdOf(result)));
        assertThat(recorded).extracting(InMemorySessionEventSink.RecordedEvent::type)
                .containsExactly("SESSION_CONSENT_RECORDED", "SESSION_STARTED");
        assertThat(recorded.get(0).payload()).containsEntry("consentVersion", catalog.current().version())
                .containsEntry("textHash", catalog.current().textHash());
        assertThat(recorded.get(1).payload()).containsEntry("attemptId", attempt.getId())
                .containsEntry("studentId", STUDENT).containsEntry("deviceKeyId", device.keyId())
                .containsEntry("installId", installId).containsEntry("appVersion", "1.0.0")
                .containsEntry("os", "Windows 11");
        assertThat(recorded.toString()).doesNotContain(tokenOf(result)).doesNotContain(code);
    }

    @Test
    void theEventsOfTheExchangeAreCounted() throws Exception {
        double startedBefore = meters.counter(SessionMetrics.EVENTS, "type", "SESSION_STARTED").count();
        double consentBefore = meters.counter(SessionMetrics.EVENTS, "type", "SESSION_CONSENT_RECORDED").count();
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        exchange(body(issueCode(attempt), UUID.randomUUID().toString(), consent())).andExpect(status().isCreated());

        assertThat(meters.counter(SessionMetrics.EVENTS, "type", "SESSION_STARTED").count())
                .isEqualTo(startedBefore + 1);
        assertThat(meters.counter(SessionMetrics.EVENTS, "type", "SESSION_CONSENT_RECORDED").count())
                .isEqualTo(consentBefore + 1);
    }

    @Test
    void theTokenNeverOutlivesTheDeadlinePlusTheGrace() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START.plus(Duration.ofMinutes(5))));

        exchange(validBody(issueCode(attempt))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.expires_at").value("2026-10-03T12:15:00Z"));
    }

    @Test
    void pairingDuringLateWindowOpensSessionCappedAtLateClose() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);
        attempt.applyActivation("late-key", START.minus(Duration.ofHours(2)), START.minus(Duration.ofHours(2)),
                START.minus(Duration.ofHours(1)), null);
        attempt.recordTimeLimitPolicy(AttemptEntity.TIME_LIMIT_MARK_LATE, START.plus(Duration.ofHours(47)),
                Duration.ofMinutes(10));
        attemptRepository.save(attempt);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START.minus(Duration.ofHours(1))));

        exchange(validBody(code)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.attempt_deadline").value("2026-10-03T11:00:00Z"))
                .andExpect(jsonPath("$.expires_at").value("2026-10-03T12:30:00Z"));
        assertThat(sessionStoreTotalDeadline(attempt.getId()))
                .isEqualTo(START.plus(Duration.ofHours(47)).minus(Duration.ofMinutes(10)));
    }

    @Test
    void anUnlimitedAttemptExchangesWithANullDeadlineAndATtlOnlyToken() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.empty());

        exchange(validBody(issueCode(attempt))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.attempt_deadline").value(nullValue()))
                .andExpect(jsonPath("$.expires_at").value("2026-10-03T12:30:00Z"));
    }

    @Test
    void exchangedSessionTokenAndGatewayHeadersReachARealPrivateContainerRoute() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        ResultActions exchange = exchange(validBody(issueCode(attempt))).andExpect(status().isCreated());
        String sessionId = sessionIdOf(exchange);
        String sessionToken = tokenOf(exchange);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/practical-challenge/assessment/sessions/" + sessionId + "/dev/ping?scope=INGEST")
                .header("Authorization", "Bearer " + sessionToken)
                .header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", attempt.getId())
                .header("X-Organization-Id", attempt.getOrganizationId().toString())
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()));
    }

    @Test
    void aMissingInstallIdIsRejectedAndTheCodeIsNotConsumed() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);

        exchange(body(code, null, consent())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "validation-error"));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
        exchange(validBody(code)).andExpect(status().isCreated());
    }

    @Test
    void anInstallIdThatIsNotAUuidIsRejectedAndTheCodeIsNotConsumed() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);

        exchange(body(code, "not-a-uuid", consent())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "validation-error"));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
    }

    @Test
    void aBadDeviceKeyIsRejectedAndTheCodeIsNotConsumed() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);
        String body = body(code, UUID.randomUUID().toString(), consent()).replace(device.publicKeyBase64(),
                "AAAA");

        exchange(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "validation-error"))
                .andExpect(jsonPath("$.message").value(not(containsString("AAAA"))));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
    }

    @Test
    void aMalformedBodyIsRejected() throws Exception {
        exchange("{not json").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "malformed-request-body"));
        exchange("").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "malformed-request-body"));
    }

    @Test
    void aMissingConsentAnswers422AndTheCodeIsNotConsumed() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);

        exchange(body(code, UUID.randomUUID().toString(), null)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "consent-required"));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
        assertThat(consentRepository.findByAttemptIdOrderByRecordedAtAsc(attempt.getId())).isEmpty();
    }

    @Test
    void aConsentOfAnUnknownVersionAnswers422AndTheCodeStillWorks() throws Exception {
        assertConsentRefusedButCodeKept(ConsentFixture.json("99", ACCEPTED_AT, catalog.current().textHash()),
                "ya no está vigente");
    }

    @Test
    void aConsentWithAnotherHashAnswers422AndTheCodeStillWorks() throws Exception {
        assertConsentRefusedButCodeKept(ConsentFixture.json(catalog.current().version(), ACCEPTED_AT, "abc123"),
                "no coincide");
    }

    @Test
    void aConsentAcceptedInTheFutureAnswers422AndTheCodeStillWorks() throws Exception {
        assertConsentRefusedButCodeKept(ConsentFixture.json(catalog, clock.instant().plus(Duration.ofMinutes(5))),
                "posterior a la hora actual");
    }

    @Test
    void aConsentWithoutAcceptanceTimeAnswers422AndTheCodeStillWorks() throws Exception {
        assertConsentRefusedButCodeKept("{\"version\":\"" + catalog.current().version() + "\",\"text_hash\":\""
                + catalog.current().textHash() + "\"}", "Falta la fecha");
    }

    private void assertConsentRefusedButCodeKept(String badConsent, String detailPart) throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);

        exchange(body(code, UUID.randomUUID().toString(), badConsent)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "consent-required"))
                .andExpect(jsonPath("$.detail").value(containsString(detailPart)));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
        assertThat(consentRepository.findByAttemptIdOrderByRecordedAtAsc(attempt.getId())).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from assessment_sessions where attempt_id = ?", Long.class,
                attempt.getId())).isZero();
        exchange(validBody(code)).andExpect(status().isCreated());
    }

    @Test
    void anUnknownCodeIsInvalid() throws Exception {
        exchange(validBody("ZZZZ-ZZZZ")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "pairing-code-invalid"));
    }

    @Test
    void aReusedCodeIsInvalidAndNoSecondSessionExists() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);
        exchange(validBody(code)).andExpect(status().isCreated());

        exchange(validBody(code)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "pairing-code-invalid"));

        assertThat(jdbc.queryForObject("select count(*) from assessment_sessions where attempt_id = ?", Long.class,
                attempt.getId())).isEqualTo(1);
    }

    @Test
    void anExpiredCodeIsInvalid() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));

        exchange(validBody(code)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "pairing-code-invalid"));
    }

    @Test
    void aReplacedCodeIsInvalid() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String first = issueCode(attempt);
        String second = issueCode(attempt);

        exchange(validBody(first)).andExpect(status().isUnauthorized());
        exchange(validBody(second)).andExpect(status().isCreated());
    }

    @Test
    void exchangeIsAnonymousAtTheGateway() throws Exception {
        mockMvc.perform(post(URL).header("X-Assessment-Contract", "1.0")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theContractHeaderIsRequired() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);

        mockMvc.perform(post(URL).header("X-Principal-Type", "user").header("X-User-Id", STUDENT)
            .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                        .header("X-User-Roles", "STUDENT").contentType(MediaType.APPLICATION_JSON).content(validBody(code)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "unsupported-contract-version"));
        mockMvc.perform(post(URL).header("X-Principal-Type", "user").header("X-User-Id", STUDENT)
            .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                        .header("X-User-Roles", "STUDENT").header("X-Assessment-Contract", "2.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody(code)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "unsupported-contract-version"));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
    }

    @Test
    void anIneligibleEnvironmentIsRefusedAndTheCodeIsNotBurnt() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);
        when(eligibility.isEligible(any())).thenReturn(false);

        exchange(validBody(code)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "environment-not-eligible"));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
        assertThat(rowOf(attempt.getId()).getLiveAttemptId()).isEqualTo(attempt.getId());
        when(eligibility.isEligible(any())).thenReturn(true);
        exchange(validBody(code)).andExpect(status().isCreated());
    }

    @Test
    void anAttemptThatIsNoLongerInProgressIsRefusedAndTheCodeIsNotBurnt() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START.minusSeconds(1)));

        exchange(validBody(code)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "attempt-not-active"));

        assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
    }

    @Test
    void aSubmittedAttemptIsRefused() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String code = issueCode(attempt);
        attempt.recordSubmission("abc123");
        attemptRepository.save(attempt);

        exchange(validBody(code)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "attempt-not-active"));
    }

    @Test
    void twoParallelExchangesWithTheSameCodeLeaveOneSession() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String body = validBody(issueCode(attempt));

        List<Object> statuses = Concurrently.run(2,
                () -> mockMvc.perform(request(body)).andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(201, 401);
        assertThat(jdbc.queryForObject("select count(*) from assessment_sessions where attempt_id = ?", Long.class,
                attempt.getId())).isEqualTo(1);
    }

    @Test
    void aJavaScriptAttemptAlsoGetsTheComposedMockStackAndSnapshot() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        String profileId = jdbc.queryForObject("select ct.profile_id from challenge_types ct "
                + "join practical_challenges c on c.challenge_type_id = ct.challenge_type_id "
                + "where c.practical_challenge_id = ?", String.class, attempt.getPracticalChallenge().getId());
        languageRepository.save(ar.edu.utn.frc.tup.p4.entities.LanguageEntity.builder()
                .id("js-pairing").name("JAVASCRIPT").build());
        jdbc.update("update profiles set language_id = ? where profile_id = ?", "js-pairing", profileId);
        ResultActions result = exchange(validBody(issueCode(attempt))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.stack.toolchains.length()").value(2))
                .andExpect(jsonPath("$.stack.toolchains[0].alias").value("maven"))
                .andExpect(jsonPath("$.stack.toolchains[0].image").value(MockChallengeEnvironmentAdapter.MAVEN_IMAGE))
                .andExpect(jsonPath("$.stack.toolchains[1].alias").value("node"))
                .andExpect(jsonPath("$.stack.toolchains[1].image").value(MockChallengeEnvironmentAdapter.NODE_IMAGE));
        var row = jdbc.queryForMap("select stack_snapshot from assessment_sessions where session_id = ?",
                UUID.fromString(sessionIdOf(result)));
        var snapshot = MAPPER.readTree((String) row.get("STACK_SNAPSHOT"));
        var delivered = MAPPER.readTree(result.andReturn().getResponse().getContentAsString()).get("stack");
        assertThat(snapshot).isEqualTo(delivered);
        assertThat(snapshot.get("schema_version").asInt()).isEqualTo(1);
    }

    @Test
    void aStackWithTwoToolchainsIsDeliveredAndSnapshottedUnchanged() throws Exception {
        String digest = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
        Map<String, Object> limits = Map.of("cpus", 2, "memory_mb", 2048, "timeout_sec", 600, "pids", 512);
        Map<String, Object> stack = Map.of("schema_version", 1, "services", List.of(), "ports", List.of(),
                "toolchains", List.of(
                        Map.of("alias", "maven", "image", "maven@sha256:" + digest, "workdir", "/workspace",
                                "kinds", List.of("BUILD", "RUN", "TEST"), "limits", limits),
                        Map.of("alias", "node", "image", "node@sha256:" + digest, "workdir", "/workspace",
                                "kinds", List.of("BUILD", "RUN", "TEST"), "limits", limits)),
                "network", Map.of("egress", "ALLOWLIST", "hosts", List.of("repo.maven.apache.org",
                        "registry.npmjs.org")));
        org.mockito.Mockito.doReturn(stack).when(environment).stackOf(any());
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        ResultActions result = exchange(validBody(issueCode(attempt))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.stack.toolchains[0].alias").value("maven"))
                .andExpect(jsonPath("$.stack.toolchains[1].alias").value("node"));

        var row = jdbc.queryForMap("select stack_snapshot from assessment_sessions where session_id = ?",
                UUID.fromString(sessionIdOf(result)));
        var snapshot = MAPPER.readTree((String) row.get("STACK_SNAPSHOT"));
        var delivered = MAPPER.readTree(result.andReturn().getResponse().getContentAsString()).get("stack");
        assertThat(snapshot).isEqualTo(delivered).isEqualTo(MAPPER.valueToTree(stack));
    }

    @Nested
    @Import(FixedClockConfig.class)
    @TestPropertySource(properties = "app.assessment.stack.languages.sql.image=" + SQL_IMAGE)
    class WithAConfiguredSqlRunnerImage {

        @Test
        void deliversAndSnapshotsThePinnedRunnerImage() throws Exception {
            AttemptEntity attempt = createSqlGitAttempt();

            ResultActions result = exchange(validBody(issueCode(attempt)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.exercise_kind").value("SQL"))
                    .andExpect(jsonPath("$.stack.runner_images.length()").value(1))
                    .andExpect(jsonPath("$.stack.runner_images[0].name").value("sql"))
                    .andExpect(jsonPath("$.stack.runner_images[0].image").value(SQL_IMAGE));

            JsonNode delivered = MAPPER.readTree(result.andReturn().getResponse().getContentAsString());
            Map<String, Object> row = jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                    UUID.fromString(sessionIdOf(result)));
            JsonNode snapshot = MAPPER.readTree((String) row.get("STACK_SNAPSHOT"));

            assertThat(snapshot).isEqualTo(delivered.get("stack"));
            assertThat(snapshot.get("runner_images").get(0).get("image").asText()).isEqualTo(SQL_IMAGE);
        }
    }

    @Nested
    @Import(FixedClockConfig.class)
    @TestPropertySource(properties = "app.assessment.stack.languages.sql.image=ghcr.io/example/sql-runner:latest")
    class WithAnInvalidSqlRunnerImage {

        @Test
        void answers503NamingTheSettingAndDoesNotBurnTheCode() throws Exception {
            AttemptEntity attempt = createSqlGitAttempt();
            String code = issueCode(attempt);

            exchange(validBody(code))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message", containsString("app.assessment.stack.languages.sql.image")));

            assertThat(rowOf(attempt.getId()).getConsumedAt()).isNull();
        }
    }

}
