package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * 6548: errors and operation logs must allow diagnosis without tokens, keys, private tests
 * or personal bodies. The rejection path is the one that writes an operation log, so it is
 * the one exercised with canaries in the sensitive fields.
 */
class AssessmentLogHygieneTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-06T12:00:00Z"), ZoneOffset.UTC);
    private static final String TOKEN_CANARY = "token-canary-8f3a";
    private static final String KEY_CANARY = "key-canary-77b1";
    private static final String PAYLOAD_CANARY = "payload-canary-c21b";
    private static final String SIGNATURE_CANARY = "signature-canary-4d9e";

    private final Logger logger = (Logger) LoggerFactory.getLogger("ar.edu.utn.frc.tup.p4.assessment");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attachAppender() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    @Test
    void aRejectedBatchLeavesDiagnosticLogsWithoutSecretsOrPayloadContent() throws IOException {
        AssessmentBatchAppendPort appendPort = mock(AssessmentBatchAppendPort.class);
        AssessmentRejectionEvidencePort evidence = mock(AssessmentRejectionEvidencePort.class);
        doThrow(new IllegalStateException("database down")).when(evidence).record(any(), any(), any());
        AssessmentIngestionProperties properties = new AssessmentIngestionProperties(1_048_576L, 500, 1L);
        AssessmentBatchIngestionService service = new AssessmentBatchIngestionService(appendPort, properties,
                new IngestionRateLimiter(properties, CLOCK), evidence, mock(SessionLivenessService.class), CLOCK);
        AssessmentBatch batch = batchWithCanaries();

        assertThatThrownBy(() -> service.ingest(
                new AuthenticatedAssessmentSession(batch.sessionId(), KEY_CANARY, TOKEN_CANARY), batch))
                .isInstanceOf(AssessmentIngestionException.class);

        String logs = appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n"));
        assertThat(logs).isNotEmpty();
        assertThat(logs).doesNotContain(TOKEN_CANARY)
                .doesNotContain(KEY_CANARY)
                .doesNotContain(PAYLOAD_CANARY)
                .doesNotContain(SIGNATURE_CANARY);
    }

    private AssessmentBatch batchWithCanaries() throws IOException {
        JsonNode eventFixture = readFixture("/assessment-contract/client-event-v1.json");
        JsonNode input = eventFixture.get("input");
        JsonNode expected = eventFixture.get("expected");
        ObjectNode payload = MAPPER.createObjectNode().put("canary", PAYLOAD_CANARY);
        ClientEventEnvelope event = new ClientEventEnvelope(
                UUID.fromString(input.get("eventId").asString()),
                UUID.fromString(input.get("sessionId").asString()),
                AssessmentStream.CLIENT,
                input.get("seq").longValue(),
                input.get("clientTs").asString(),
                input.get("type").asString(),
                input.get("typeVersion").intValue(),
                payload,
                expected.get("payloadHash").asString(),
                expected.get("prevHash").asString(),
                expected.get("eventHash").asString(),
                AssessmentEventSource.AGENT);
        return new AssessmentBatch(UUID.randomUUID(), event.sessionId(), AssessmentStream.CLIENT, 1, 1,
                List.of(event), null, expected.get("prevHash").asString(), "2026-10-06T12:00:00.000Z",
                KEY_CANARY, expected.get("payloadHash").asString(), SIGNATURE_CANARY);
    }

    private JsonNode readFixture(String resource) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing fixture " + resource);
            }
            return MAPPER.readTree(stream);
        }
    }
}
