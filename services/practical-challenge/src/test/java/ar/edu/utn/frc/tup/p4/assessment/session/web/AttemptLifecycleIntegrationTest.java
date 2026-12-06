package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient.Paired;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:lifecycle-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class AttemptLifecycleIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final String ATTEMPTS = "/api/practical-challenge/attempts/";
    private static final String ORGANIZATION = "7e570000-0000-4000-8000-000000000001";
    private static final String FOREIGN_ORGANIZATION = "7e570000-0000-4000-8000-000000000002";
    private static final String SERVICE_SCOPE = "practical-challenge.ping.read";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PairingCodeService pairingCodes;

    @Autowired
    private ConsentCatalog catalog;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AssessmentSessionJpaRepository sessionRepository;

    @Autowired
    private ApplicationContext context;

    private SessionTestClient client;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(START);
        client = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant);
    }

    private AttemptEntity activationAttempt() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
        jdbc.update("update attempts set activation_required = true where attempt_id = ?", attempt.getId());
        return attempt;
    }

    private HttpHeaders service() {
        return service("MS," + SERVICE_SCOPE, ORGANIZATION);
    }

    private HttpHeaders service(String scopes) {
        return service(scopes, ORGANIZATION);
    }

    private HttpHeaders service(String scopes, String organization) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, organization);
        return headers;
    }

    private String activationBody(AttemptEntity attempt, String key, String session) {
        return "{\"attempt_id\":\"" + attempt.getId() + "\",\"student_id\":\"" + attempt.getStudentId()
                + "\",\"course_id\":null,\"started_at\":\"" + START + "\",\"deadline\":null,"
                + "\"activation_key\":\"" + key + "\",\"desktop_session_id\":"
                + (session == null ? "null" : "\"" + session + "\"") + "}";
    }

    private ResultActions activate(AttemptEntity attempt, String key, String session) throws Exception {
        return activate(attempt, key, session, service());
    }

    private ResultActions activate(AttemptEntity attempt, String key, String session, HttpHeaders headers)
            throws Exception {
        return mockMvc.perform(post(ATTEMPTS + attempt.getId() + "/activation").headers(headers)
                .contentType(MediaType.APPLICATION_JSON).content(activationBody(attempt, key, session)));
    }

    private ResultActions abort(AttemptEntity attempt, HttpHeaders headers) throws Exception {
        return abort(attempt.getId(), UUID.randomUUID().toString(), headers);
    }

    private ResultActions abort(String attemptId, String key, HttpHeaders headers) throws Exception {
        String body = "{\"attempt_id\":\"" + attemptId + "\",\"abort_key\":\"" + key
                + "\",\"reason\":\"PREPARATION_TIMEOUT\",\"detail\":\"test\"}";
        return mockMvc.perform(post(ATTEMPTS + attemptId + "/abort").headers(headers)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void activatesOnceAndReplaysTheSameIdentity() throws Exception {
        AttemptEntity attempt = activationAttempt();
        Paired paired = client.pair(attempt);
        client.ready(paired).andExpect(status().isNoContent());
        String key = UUID.randomUUID().toString();

        activate(attempt, key, paired.sessionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVATED"))
                .andExpect(jsonPath("$.activation_key").value(key))
                .andExpect(jsonPath("$.already_activated").value(false))
                .andExpect(jsonPath("$.data_plane_allowed").value(true));
        activate(attempt, key, paired.sessionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.already_activated").value(true));
        activate(attempt, UUID.randomUUID().toString(), paired.sessionId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ALREADY_ACTIVATED"));

        assertThat(jdbc.queryForObject("select activation_key from attempts where attempt_id = ?", String.class,
                attempt.getId())).isEqualTo(key);
    }

    @Test
    void refusesActivationOfAConnectedDesktopThatDidNotSayItIsReady() throws Exception {
        AttemptEntity attempt = activationAttempt();
        Paired paired = client.pair(attempt);

        // An app without the readiness signal (an older one) is connected but never activates.
        activate(attempt, UUID.randomUUID().toString(), paired.sessionId()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_DESKTOP_NOT_CONNECTED"))
                .andExpect(jsonPath("$.params.retryable").value(true))
                .andExpect(jsonPath("$.params.desktop_ready").value(false));
    }

    @Test
    void refusesActivationWithoutAConnectedDesktop() throws Exception {
        AttemptEntity attempt = activationAttempt();

        activate(attempt, UUID.randomUUID().toString(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_DESKTOP_NOT_CONNECTED"))
                .andExpect(jsonPath("$.params.retryable").value(true));
    }

    @Test
    void abortsTechnicallyRevokesTheSessionAndReportsCleanupPending() throws Exception {
        AttemptEntity attempt = activationAttempt();
        Paired paired = client.pair(attempt);
        String abortBody = "{\"attempt_id\":\"" + attempt.getId() + "\",\"abort_key\":\""
                + UUID.randomUUID() + "\",\"reason\":\"PREPARATION_TIMEOUT\",\"detail\":\"test\"}";

        mockMvc.perform(post(ATTEMPTS + attempt.getId() + "/abort").headers(service())
                        .contentType(MediaType.APPLICATION_JSON).content(abortBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ABORTED"))
                .andExpect(jsonPath("$.revoked_sessions").value(1))
                .andExpect(jsonPath("$.cleanup_confirmed").value(false));

        assertThat(sessionRepository.findById(UUID.fromString(paired.sessionId())).orElseThrow().getState().name())
                .isEqualTo("REVOKED");
    }

    @Test
    void anAbortOfAnActivatedAttemptIsReconcilableButNotCancelled() throws Exception {
        AttemptEntity attempt = activationAttempt();
        Paired paired = client.pair(attempt);
        client.ready(paired).andExpect(status().isNoContent());
        activate(attempt, "key", paired.sessionId()).andExpect(status().isOk());

        String abortBody = "{\"attempt_id\":\"" + attempt.getId() + "\",\"abort_key\":\"abort\","
                + "\"reason\":\"ACTIVATION_REFUSED\",\"detail\":null}";
        mockMvc.perform(post(ATTEMPTS + attempt.getId() + "/abort").headers(service())
                        .contentType(MediaType.APPLICATION_JSON).content(abortBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ALREADY_ACTIVATED"))
                .andExpect(jsonPath("$.params.activation_key").value("key"));
    }

    @Test
    void deniesLifecycleCommandsWithoutTheServiceScope() throws Exception {
        AttemptEntity attempt = activationAttempt();
        String key = UUID.randomUUID().toString();

        activate(attempt, key, null, service("MS")).andExpect(status().isForbidden());
        abort(attempt, service("MS")).andExpect(status().isForbidden());
    }

    @Test
    void deniesLifecycleCommandsWithAWrongServiceScope() throws Exception {
        AttemptEntity attempt = activationAttempt();
        String key = UUID.randomUUID().toString();

        activate(attempt, key, null, service("MS,practical-challenge.attempt.write"))
                .andExpect(status().isForbidden());
        abort(attempt, service("MS,practical-challenge.attempt.write")).andExpect(status().isForbidden());
    }

    @Test
    void keepsTheServiceRoleGuardEvenWithTheServiceScope() throws Exception {
        AttemptEntity attempt = activationAttempt();
        String key = UUID.randomUUID().toString();

        activate(attempt, key, null, service(SERVICE_SCOPE)).andExpect(status().isForbidden());
        abort(attempt, service(SERVICE_SCOPE)).andExpect(status().isForbidden());
    }

    @Test
    void deniesLifecycleCommandsFromAForeignOrganization() throws Exception {
        AttemptEntity attempt = activationAttempt();
        String key = UUID.randomUUID().toString();
        HttpHeaders foreign = service("MS," + SERVICE_SCOPE, FOREIGN_ORGANIZATION);

        activate(attempt, key, null, foreign).andExpect(status().isNotFound());
        abort(attempt, foreign).andExpect(status().isNotFound());
    }

    @Test
    void permitsLifecycleCommandsWithTheServiceScopeAndOrganization() throws Exception {
        AttemptEntity activation = activationAttempt();
        Paired paired = client.pair(activation);
        client.ready(paired).andExpect(status().isNoContent());
        activate(activation, UUID.randomUUID().toString(), paired.sessionId()).andExpect(status().isOk());

        AttemptEntity aborted = activationAttempt();
        abort(aborted, service()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ABORTED"));
    }

    @Test
    void anAbsentAttemptAbortIsFencedAcknowledgedAndReplayed() throws Exception {
        String attemptId = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();

        abort(attemptId, key, service()).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId))
                .andExpect(jsonPath("$.status").value("ABORTED"))
                .andExpect(jsonPath("$.abort_key").value(key))
                .andExpect(jsonPath("$.already_aborted").value(false))
                .andExpect(jsonPath("$.cleanup_state").value("NOT_REQUIRED"))
                .andExpect(jsonPath("$.cleanup_confirmed").value(true));

        abort(attemptId, key, service()).andExpect(status().isOk())
                .andExpect(jsonPath("$.already_aborted").value(true))
                .andExpect(jsonPath("$.abort_key").value(key));

        abort(attemptId, UUID.randomUUID().toString(), service()).andExpect(status().isOk())
                .andExpect(jsonPath("$.already_aborted").value(true))
                .andExpect(jsonPath("$.abort_key").value(key));

        assertThat(jdbc.queryForObject("select abort_key from attempt_abort_fences "
                + "where organization_id = ? and attempt_id = ?", String.class, UUID.fromString(ORGANIZATION),
                attemptId)).isEqualTo(key);
    }

    @Test
    void anAbsentAbortWithoutTheServiceOrganizationIsForbiddenBeforeTheFence() throws Exception {
        String attemptId = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS," + SERVICE_SCOPE);

        abort(attemptId, UUID.randomUUID().toString(), headers).andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("select count(*) from attempt_abort_fences where attempt_id = ?",
                Integer.class, attemptId)).isZero();
    }

    @Test
    void anAbsentAbortFenceDoesNotOverwriteAnotherOrganization() throws Exception {
        String attemptId = UUID.randomUUID().toString();
        String firstKey = UUID.randomUUID().toString();
        String secondKey = UUID.randomUUID().toString();

        abort(attemptId, firstKey, service()).andExpect(status().isOk());
        abort(attemptId, secondKey, service("MS," + SERVICE_SCOPE, FOREIGN_ORGANIZATION))
                .andExpect(status().isOk()).andExpect(jsonPath("$.abort_key").value(secondKey));

        assertThat(jdbc.queryForObject("select abort_key from attempt_abort_fences "
                + "where organization_id = ? and attempt_id = ?", String.class, UUID.fromString(ORGANIZATION),
                attemptId)).isEqualTo(firstKey);
        assertThat(jdbc.queryForObject("select abort_key from attempt_abort_fences "
                + "where organization_id = ? and attempt_id = ?", String.class,
                UUID.fromString(FOREIGN_ORGANIZATION), attemptId)).isEqualTo(secondKey);
    }
}
