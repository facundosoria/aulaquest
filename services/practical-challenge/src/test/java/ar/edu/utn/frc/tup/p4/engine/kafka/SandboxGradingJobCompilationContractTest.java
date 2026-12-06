package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.RegradeResultHandler;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Optional compilation evidence through the real REST deserializer and the shared listener adapter.
 */
class SandboxGradingJobCompilationContractTest {

    private static final String EXECUTION_ID = "550e8400-e29b-41d4-a716-446655440000";

    @ParameterizedTest
    @MethodSource("emptyResults")
    void emptyResultsRespectCompilationEvidence(String compilation, String suites, String tests, boolean noCompile) {
        SandboxGradingJobPayload body = fetch(compilation + suites + tests);

        SandboxResult result = throughListener(body);

        assertEquals(noCompile, result.isGraded());
        if (noCompile) {
            assertEquals("The solution did not compile.", result.getRunnerResult().getCompilationError());
            assertEquals(0, result.getTestsTotal());
            assertTrue(result.getRunnerResult().getCases().isEmpty());
        } else {
            assertNull(result.getRunnerResult());
            assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
            assertTrue(result.getUngradedFeedback().contains("Error del entorno"));
        }
    }

    private static Stream<Arguments> emptyResults() {
        List<Arguments> matrix = new ArrayList<>();
        List<String> compilationValues = List.of("", ",\"compilation\":null", ",\"compilation\":{}",
                ",\"compilation\":{\"status\":null}", ",\"compilation\":{\"status\":\"\"}",
                ",\"compilation\":{\"status\":\"  \"}", ",\"compilation\":{\"status\":\"OK\"}",
                ",\"compilation\":{\"status\":\"FAILED\"}", ",\"compilation\":{\"status\":\"FUTURE\"}");
        for (int index = 0; index < compilationValues.size(); index++) {
            for (String suites : List.of("", ",\"suites\":null", ",\"suites\":[]")) {
                for (String tests : List.of("", ",\"tests\":null", ",\"tests\":[]")) {
                    boolean noCompile = index == 7;
                    matrix.add(Arguments.of(compilationValues.get(index), suites, tests, noCompile));
                }
            }
        }
        return matrix.stream();
    }

    @ParameterizedTest
    @MethodSource("nonemptyResults")
    void nonemptyResultsRespectContradictionsAndKeepSyntheticCases(String compilation, String lists,
            boolean graded, boolean timedOut) {
        SandboxResult result = throughListener(fetch(compilation + lists + ",\"score\":{\"earned\":0,\"max\":100}"));

        assertEquals(graded, result.isGraded());
        if (graded) {
            assertFalse(result.getRunnerResult().hasCompilationError());
            assertEquals(1, result.getTestsTotal());
            assertEquals(timedOut, result.getRunnerResult().getCases().get(0).isTimedOut());
            assertTrue(result.getRunnerResult().getCases().get(0).isTimeUnknown() || timedOut);
        } else {
            assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getUngradedReason());
            assertNull(result.getRunnerResult());
        }
    }

    private static Stream<Arguments> nonemptyResults() {
        List<Arguments> matrix = new ArrayList<>();
        for (String compilation : List.of("", "OK", "FAILED", "FUTURE")) {
            String evidence = compilation.isEmpty() ? "" : ",\"compilation\":{\"status\":\"" + compilation + "\"}";
            boolean graded = compilation.isEmpty() || "OK".equals(compilation);
            matrix.add(Arguments.of(evidence,
                    ",\"tests\":[{\"class_name\":\"MainTest\",\"method_name\":\"adds\",\"status\":\"PASSED\"}]",
                    graded, false));
            for (String status : List.of("TIMEOUT", "OOM", "ERROR")) {
                matrix.add(Arguments.of(evidence, ",\"suites\":[{\"id\":\"suite\",\"status\":\"" + status + "\"}]",
                        graded, !"ERROR".equals(status)));
            }
            matrix.add(Arguments.of(evidence, ",\"suites\":[{\"id\":\"suite\",\"status\":\"COMPLETED\"}]",
                    false, false));
        }
        return matrix.stream();
    }

    private SandboxGradingJobPayload fetch(String fields) {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient client = new RestSandboxResultClient(builder.build(), new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
        server.expect(requestTo("http://gateway.test/api/sandbox/executions/" + EXECUTION_ID + "?organization_id="
                + SandboxOrganizationResolverTestSupport.ORGANIZATION_ID))
                .andRespond(withSuccess("{\"execution_id\":\"" + EXECUTION_ID + "\",\"status\":\"COMPLETED\""
                        + ",\"score\":{\"earned\":50,\"max\":100}" + fields + "}", MediaType.APPLICATION_JSON));

        SandboxGradingJobPayload body = client.fetchGradingJobResult(EXECUTION_ID);
        server.verify();
        return body;
    }

    private SandboxResult throughListener(SandboxGradingJobPayload body) {
        SandboxResultClient client = mock(SandboxResultClient.class);
        SandboxResultProcessor processor = mock(SandboxResultProcessor.class);
        EngineKafkaProperties properties = new EngineKafkaProperties();
        when(processor.hasPending(EXECUTION_ID)).thenReturn(true);
        when(client.fetchGradingJobResult(EXECUTION_ID)).thenReturn(body);
        SandboxResultListener listener = new SandboxResultListener(properties, new SandboxClientProperties(),
                new SandboxResultAdapter(), client, processor, mock(RegradeResultHandler.class));

        listener.onEvent(new EventEnvelope<>(UUID.randomUUID(), properties.getResultEventType(), 1, Instant.now(),
                "sandbox", SandboxExecutionCompletedPayload.builder().executionId(EXECUTION_ID).status("COMPLETED").build()));

        ArgumentCaptor<SandboxResult> result = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(result.capture());
        return result.getValue();
    }
}
