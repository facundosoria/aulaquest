package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;

import org.apache.kafka.common.serialization.Deserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.core.type.TypeReference;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The way back in the default schema: the event of Sandbox is read as published, the claim check is
 * fetched as a grading-job answer and the correction is completed from it.
 */
class SandboxGradingJobFlowTest {

    private static final String EXECUTION_ID = "550e8400-e29b-41d4-a716-446655440000";

    private static final String RESULT_URL = "http://gateway.test/api/sandbox/executions/" + EXECUTION_ID
            + "?organization_id=" + SandboxOrganizationResolverTestSupport.ORGANIZATION_ID;

    private final EngineKafkaProperties kafkaProperties = new EngineKafkaProperties();

    private final SandboxClientProperties clientProperties = new SandboxClientProperties();

    private final SandboxResultClient client = mock(SandboxResultClient.class);

    private final SandboxResultProcessor processor = mock(SandboxResultProcessor.class);

    private SandboxResultListener listener;

    @BeforeEach
    void createsTheListener() {
        listener = new SandboxResultListener(kafkaProperties, clientProperties, new SandboxResultAdapter(), client,
                processor, mock(RegradeResultHandler.class));
    }

    @Test
    void theRealAnswerOfSandboxIsNotTheLegacyV1ResultAndWouldBeParkedByTheV1Adapter() {
        SandboxExecutionResultPayload asLegacy = tools.jackson.databind.json.JsonMapper.builder().build()
                .readValue(SandboxContractFixtures.raw("get-execution-completed.json"),
                        SandboxExecutionResultPayload.class);

        assertEquals("COMPLETED", asLegacy.getStatus());
        assertThrows(InvalidSandboxResultException.class,
                () -> new SandboxResultAdapter().toResult(EXECUTION_ID, asLegacy));
    }

    @Test
    void theGradingJobSchemaIsTheDefault() {
        assertEquals("grading-job", clientProperties.getResultSchema());
        assertEquals(ResultSchema.GRADING_JOB, ResultSchema.of(clientProperties.getResultSchema()));
    }

    @Test
    void theSchemaIsReadFromItsConfiguredName() {
        assertEquals(ResultSchema.V1, ResultSchema.of("v1"));
        assertEquals(ResultSchema.V2, ResultSchema.of(" V2 "));
        assertEquals(ResultSchema.GRADING_JOB, ResultSchema.of(null));
        assertEquals(ResultSchema.GRADING_JOB, ResultSchema.of(""));
        assertEquals(ResultSchema.GRADING_JOB, ResultSchema.of("  "));
        assertEquals(ResultSchema.GRADING_JOB, ResultSchema.of("grading-job"));
        assertEquals(ResultSchema.GRADING_JOB, ResultSchema.of(" GRADING-JOB "));
    }

    @Test
    void anUnknownSchemaIsRejectedInsteadOfSilentlyReadAsTheDefault() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> ResultSchema.of("v3"));

        assertTrue(unknown.getMessage().contains("v3"));
        assertThrows(IllegalArgumentException.class, () -> ResultSchema.of("garbage"));
        assertThrows(IllegalArgumentException.class, () -> ResultSchema.of("grading_job"));
    }

    @Test
    void theEventIsReadAsSandboxPublishesIt() {
        Deserializer<EventEnvelope<SandboxExecutionCompletedPayload>> deserializer = new JacksonJsonDeserializer<>(
                new TypeReference<EventEnvelope<SandboxExecutionCompletedPayload>>() { }, false);

        EventEnvelope<SandboxExecutionCompletedPayload> event = deserializer.deserialize("sandbox.events",
                SandboxContractFixtures.raw("execution-completed-event.json").getBytes(StandardCharsets.UTF_8));

        assertEquals("EXECUTION_COMPLETED", event.eventType());
        assertEquals(EXECUTION_ID, event.payload().getExecutionId());
        assertEquals("COMPLETED", event.payload().getStatus());
    }

    @Test
    void aCompletedRunFetchesTheGradingJobAnswerAndCompletesTheCorrection() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchGradingJobResult(EXECUTION_ID))
                .thenReturn(SandboxContractFixtures.gradingJob("get-execution-completed.json"));

        listener.onEvent(event("COMPLETED"));

        ArgumentCaptor<SandboxResult> completed = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(completed.capture());
        assertEquals(EXECUTION_ID, completed.getValue().getSandboxExecutionId());
        assertEquals(1, completed.getValue().getRunnerResult().passedCount());
        verify(client, never()).fetchResult(any());
        verify(client, never()).fetchNormalizedResult(any());
    }

    @Test
    void aCompletedRunTheSandboxDoesNotKnowIsLeftPartial() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchGradingJobResult(EXECUTION_ID)).thenThrow(new SandboxResultNotFoundException("unknown", null));

        listener.onEvent(event("COMPLETED"));

        verify(processor, never()).process(any());
    }

    @Test
    void aCompletedRunWhoseAnswerCannotBeReadStillFailsSoItIsRetried() {
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchGradingJobResult(EXECUTION_ID)).thenThrow(new SandboxResultUnavailableException("down"));

        assertThrows(SandboxResultUnavailableException.class, () -> listener.onEvent(event("COMPLETED")));
    }

    @Test
    void aRunCutShortIsGradedWithoutFetchingAnything() {
        listener.onEvent(event("TIMEOUT"));

        verify(processor).process(any(SandboxResult.class));
        verify(client, never()).fetchGradingJobResult(any());
    }

    @Test
    void theRestClientReadsTheGradingJobAnswerOfTheClaimCheck() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient rest = new RestSandboxResultClient(builder.build(), clientProperties,
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
        server.expect(requestTo(RESULT_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer tok-1"))
                .andRespond(withSuccess(SandboxContractFixtures.raw("get-execution-completed.json"),
                        MediaType.APPLICATION_JSON));

        SandboxGradingJobPayload body = rest.fetchGradingJobResult(EXECUTION_ID);

        assertEquals(EXECUTION_ID, body.getExecutionId());
        assertEquals(4, body.getTests().size());
        assertTrue(body.getScore().getMax().signum() > 0);
        server.verify();
    }

    @Test
    void theRestClientReportsAnEmptyAnswerAsUnavailable() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient rest = new RestSandboxResultClient(builder.build(), clientProperties,
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess());

        assertThrows(SandboxResultUnavailableException.class, () -> rest.fetchGradingJobResult(EXECUTION_ID));
    }

    private EventEnvelope<SandboxExecutionCompletedPayload> event(String status) {
        return new EventEnvelope<>(UUID.randomUUID(), kafkaProperties.getResultEventType(), 1, Instant.now(),
                "tema-06-sandbox-service", SandboxExecutionCompletedPayload.builder().executionId(EXECUTION_ID).status(status).build());
    }
}
