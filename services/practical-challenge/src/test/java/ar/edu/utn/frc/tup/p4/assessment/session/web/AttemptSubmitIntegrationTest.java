package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink.RecordedEvent;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.services.AttemptExecutionService;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient.Paired;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The submit route of the desktop app (CON-208) against the real session filter, the real
 * freeze and the real attempt table. Only the Git provider side (head and tree), the Sandbox
 * hand-over and the event bus are replaced.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:submit-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class AttemptSubmitIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static final String ERROR = "https://tpi.utn.frc/errors/";

    private static final String HEAD = "0123456789abcdef0123456789abcdef01234567";

    private static final String PRIVATE_ATTEMPTS = "/api/practical-challenge/assessment/attempts/";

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
    private InMemorySessionEventSink events;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private WorkspaceService workspace;

    @MockitoBean
    private AttemptExecutionService execution;

    @MockitoBean
    private EventPublisher eventPublisher;

    private AttemptEntity attempt;

    private Paired session;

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
    void setUp() throws Exception {
        clock.set(START);
        reset(workspace, execution, eventPublisher);
        client = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant);
        attempt = new AttemptFixture(context).createAttempt("student-1");
        session = client.pair(attempt);
    }

    private ResultActions submit(String attemptId, String token) throws Exception {
        return mockMvc.perform(gatewayRequest(attemptId, token));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder gatewayRequest(
            String pathAttemptId, String token) {
        return unsignedRequest(pathAttemptId, token)
                .contentType("application/json")
                .content(client.submitBody(session, clock.instant()));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder unsignedRequest(
            String pathAttemptId, String token) {
        return post(PRIVATE_ATTEMPTS + pathAttemptId + "/submit")
                .header("X-Assessment-Contract", "1.0")
                .header("Authorization", "Bearer " + token)
                .header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", session.attemptId())
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
    }

    private void headAndTree(List<WorkspaceFile> files) {
        when(workspace.resolveDeliveryHeadSha(attempt.getId())).thenReturn(Optional.of(HEAD));
        when(workspace.getFilesForAttempt(attempt.getId(), HEAD)).thenReturn(files);
    }

    private void sandboxAccepts() {
        when(execution.execute(eq(attempt.getId()), anyList(), any())).thenReturn(AttemptExecutionResponse.builder()
                .attemptId(attempt.getId()).status(EngineResultStatus.PARTIAL_PENDING).build());
    }

    private AttemptEntity stored() {
        return attemptRepository.findById(attempt.getId()).orElseThrow();
    }

    private List<RecordedEvent> frozenEvents() {
        return events.eventsOf(UUID.fromString(session.sessionId())).stream()
                .filter(event -> "ATTEMPT_FROZEN".equals(event.type())).toList();
    }

    @Test
    void theFirstSubmitFreezesTheServerResolvedHeadPublishesOnceAndHandsOverThatTree() throws Exception {
        headAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        sandboxAccepts();

        String body = submit(attempt.getId(), session.token()).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.submitted_sha").value(HEAD))
                .andExpect(jsonPath("$.mode").value("MANUAL"))
                .andExpect(jsonPath("$.frozen_at").isNotEmpty())
                .andExpect(jsonPath("$.already_frozen").value(false))
                .andExpect(jsonPath("$.dispatch_status").value("PARTIAL_PENDING"))
                .andReturn().getResponse().getContentAsString();

        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(stored().getSubmittedSha()).isEqualTo(HEAD);
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(eventPublisher, times(1)).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(attempt.getId());
        JsonNode response = JsonMapper.builder().build().readTree(body);
        assertThat(finalized.getValue().getSubmittedAt())
                .isEqualTo(Instant.parse(response.get("frozen_at").asString()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FileContent>> sent = ArgumentCaptor.forClass(List.class);
        verify(execution).execute(eq(attempt.getId()), sent.capture(), any());
        assertThat(sent.getValue()).extracting(FileContent::getPath, FileContent::getContent)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("src/Main.java", "class Main {}"));
        assertThat(frozenEvents()).hasSize(1);
        assertThat(frozenEvents().get(0).payload()).containsEntry("mode", "MANUAL").containsEntry("submittedSha", HEAD);
    }

    @Test
    void theBearerCredentialIsAcceptedToo() throws Exception {
        headAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        sandboxAccepts();

        mockMvc.perform(gatewayRequest(attempt.getId(), session.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.already_frozen").value(false));
    }

    @Test
    void aSecondSubmitReturnsTheSameFreezeAndNeitherPublishesNorDispatchesAgain() throws Exception {
        headAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        sandboxAccepts();
        submit(attempt.getId(), session.token()).andExpect(status().isOk());
        when(workspace.resolveDeliveryHeadSha(attempt.getId()))
                .thenReturn(Optional.of("ffffffffffffffffffffffffffffffffffffffff"));

        submit(attempt.getId(), session.token()).andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted_sha").value(HEAD))
                .andExpect(jsonPath("$.mode").value("MANUAL"))
                .andExpect(jsonPath("$.already_frozen").value(true))
                .andExpect(jsonPath("$.dispatch_status").doesNotExist());

        verify(eventPublisher, times(1)).publishAttemptFinalized(any());
        verify(execution, times(1)).execute(any(), anyList(), any());
        assertThat(frozenEvents()).hasSize(1);
        assertThat(stored().getSubmittedSha()).isEqualTo(HEAD);
    }

    @Test
    void theRouteIsStillHonouredDuringTheGraceButNotAfterIt() throws Exception {
        headAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        sandboxAccepts();
        submit(attempt.getId(), session.token()).andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(9));
        submit(attempt.getId(), session.token()).andExpect(status().isOk())
                .andExpect(jsonPath("$.already_frozen").value(true));

        clock.advance(Duration.ofMinutes(2));
        submit(attempt.getId(), session.token()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "session-expired"));
        verify(execution, times(1)).execute(any(), anyList(), any());
    }

    @Test
    void aSessionWithoutTheSubmitScopeIsRefused() throws Exception {
        jdbc.update("update assessment_sessions set scopes = 'AI,GIT,INGEST' where session_id = ?",
                UUID.fromString(session.sessionId()));

        submit(attempt.getId(), session.token()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR + "access-denied"));

        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.IN_PROGRESS);
        verify(eventPublisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void aSessionOfAnotherAttemptCannotSubmitThisOneNorAnUnknownOne() throws Exception {
        AttemptEntity other = new AttemptFixture(context).createAttempt("student-2");

        submit(other.getId(), session.token()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR + "access-denied"));
        submit(UUID.randomUUID().toString(), session.token()).andExpect(status().isForbidden());

        assertThat(attemptRepository.findById(other.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.IN_PROGRESS);
        verify(eventPublisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void aMissingOrUnknownTokenIsUnauthorized() throws Exception {
        mockMvc.perform(post(PRIVATE_ATTEMPTS + attempt.getId() + "/submit")
                        .header("X-Assessment-Contract", "1.0"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "session-token-invalid"));
    }

    @Test
    void aClientSuppliedShaAndBodyAreIgnored() throws Exception {
        headAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        sandboxAccepts();

        String signed = client.submitBody(session, clock.instant());
        mockMvc.perform(unsignedRequest(attempt.getId(), session.token()).param("submitted_sha", "deadbeef")
                        .contentType("application/json")
                        .content(signed.replaceFirst("\\{", "{\"submitted_sha\":\"deadbeef\",")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.submitted_sha").value(HEAD));
    }

    // --- S3-HU16, gap G1: only the device of the current session may submit -----------------------

    @Test
    void theDeviceANewPairingReplacedCannotSubmitWithItsStillValidToken() throws Exception {
        headAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        sandboxAccepts();
        Paired replaced = session;
        Paired current = client.pair(attempt, UUID.randomUUID().toString(), new DeviceKeyFixture());

        mockMvc.perform(unsignedRequest(attempt.getId(), replaced.token()).contentType("application/json")
                        .content(client.submitBody(replaced, clock.instant())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "session-revoked"));

        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.IN_PROGRESS);
        verify(eventPublisher, never()).publishAttemptFinalized(any());

        session = current;
        submit(attempt.getId(), current.token()).andExpect(status().isOk())
                .andExpect(jsonPath("$.already_frozen").value(false));
    }

    @Test
    void theReplacedDeviceCannotNameTheCurrentSessionWithoutItsKey() throws Exception {
        Paired replaced = session;
        Paired current = client.pair(attempt, UUID.randomUUID().toString(), new DeviceKeyFixture());
        Instant now = clock.instant();
        String forged = "{\"session_id\":\"" + current.sessionId() + "\",\"signed_at\":\"" + now
                + "\",\"signature\":\"" + client.submitSignature(replaced, now) + "\"}";

        mockMvc.perform(unsignedRequest(attempt.getId(), replaced.token()).contentType("application/json")
                        .content(forged))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "signature-invalid"));
        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.IN_PROGRESS);
    }

    @Test
    void aSubmitWithoutTheSignedBodyIsRefusedAndFreezesNothing() throws Exception {
        mockMvc.perform(unsignedRequest(attempt.getId(), session.token()))
                .andExpect(status().isBadRequest());

        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.IN_PROGRESS);
        verify(eventPublisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void aStaleSignatureIsRefused() throws Exception {
        Instant signedAt = clock.instant();
        String body = client.submitBody(session, signedAt);
        clock.advance(Duration.ofMinutes(3));

        mockMvc.perform(unsignedRequest(attempt.getId(), session.token()).contentType("application/json")
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "signature-invalid"));
        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.IN_PROGRESS);
    }

    @Test
    void aSignatureForAnotherPurposeIsRefused() throws Exception {
        Instant now = clock.instant();
        String refreshSigned = "{\"session_id\":\"" + session.sessionId() + "\",\"signed_at\":\"" + now
                + "\",\"signature\":\"" + client.refreshSignature(session, now) + "\"}";

        mockMvc.perform(unsignedRequest(attempt.getId(), session.token()).contentType("application/json")
                        .content(refreshSigned))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "signature-invalid"));
    }

    @Test
    void aMissingHeadIsAConflictAndNothingIsFrozenSoTheStudentCanSubmitAgain() throws Exception {
        when(workspace.resolveDeliveryHeadSha(attempt.getId())).thenReturn(Optional.empty());

        submit(attempt.getId(), session.token()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "submission-head-unavailable"));

        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.IN_PROGRESS);
        verify(eventPublisher, never()).publishAttemptFinalized(any());
        verify(execution, never()).execute(any(), anyList(), any());
    }

    @Test
    void aSandboxHandOverFailureLeavesTheAttemptFrozenAndTheRepeatedCallDoesNotRetryIt() throws Exception {
        headAndTree(List.of(new WorkspaceFile("src/Main.java", "class Main {}")));
        when(execution.execute(eq(attempt.getId()), anyList(), any())).thenThrow(new IllegalStateException("down"));

        submit(attempt.getId(), session.token()).andExpect(status().isOk())
                .andExpect(jsonPath("$.already_frozen").value(false))
                .andExpect(jsonPath("$.submitted_sha").value(HEAD))
                .andExpect(jsonPath("$.dispatch_status").value("DISPATCH_FAILED"));

        assertThat(stored().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(stored().getSubmittedSha()).isEqualTo(HEAD);
        verify(eventPublisher, times(1)).publishAttemptFinalized(any());

        submit(attempt.getId(), session.token()).andExpect(status().isOk())
                .andExpect(jsonPath("$.already_frozen").value(true));
        verify(execution, times(1)).execute(any(), anyList(), any());
    }
}
