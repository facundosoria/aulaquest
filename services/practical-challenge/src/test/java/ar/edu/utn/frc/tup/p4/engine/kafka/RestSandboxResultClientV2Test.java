package ar.edu.utn.frc.tup.p4.engine.kafka;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Tests for the SandboxClientProperties v2 configuration.
 */
class RestSandboxResultClientV2Test {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void resultPathV2FallsBackToDefaultIfNotConfigured() {
        SandboxClientProperties properties = new SandboxClientProperties();

        assertEquals(properties.getResultPath(), properties.getResultPathV2());
    }

    @Test
    void resultPathV2UsesCustomPathIfConfigured() {
        SandboxClientProperties properties = new SandboxClientProperties();
        properties.setResultPathV2("/api/sandbox/results/v2/{executionId}");

        assertEquals("/api/sandbox/results/v2/{executionId}", properties.getResultPathV2());
    }

    @Test
    void normalizedPayloadCanBeParsedFromJson() {
        SandboxNormalizedResultPayload payload = SandboxNormalizedResultPayload.builder()
                .schemaVersion(1)
                .status("COMPLETED")
                .compiled(true)
                .tests(java.util.List.of(
                        SandboxNormalizedResultPayload.TestPayload.builder()
                                .className("app.Test")
                                .methodName("testCase")
                                .state("PASSED")
                                .build()))
                .build();

        assertEquals(1, payload.getSchemaVersion());
        assertEquals("COMPLETED", payload.getStatus());
        assertEquals(true, payload.getCompiled());
        assertEquals(1, payload.getTests().size());
        assertEquals("app.Test", payload.getTests().get(0).getClassName());
        assertEquals("testCase", payload.getTests().get(0).getMethodName());
        assertEquals("PASSED", payload.getTests().get(0).getState());
    }

    @Test
    void deserializedFromJsonContractWithUnknownFields() throws Exception {
        String json = """
                {
                  "schemaVersion": 1,
                  "status": "COMPLETED",
                  "compiled": true,
                  "unknownField": "should be ignored",
                  "tests": [
                    {
                      "className": "app.TestSuite",
                      "methodName": "testMethod",
                      "state": "PASSED",
                      "futureField": "ignored"
                    }
                  ]
                }
                """;

        SandboxNormalizedResultPayload result = JSON.readValue(json, SandboxNormalizedResultPayload.class);

        assertNotNull(result);
        assertEquals(1, result.getSchemaVersion());
        assertEquals("COMPLETED", result.getStatus());
        assertEquals(true, result.getCompiled());
        assertEquals(1, result.getTests().size());
        assertEquals("app.TestSuite", result.getTests().get(0).getClassName());
        assertEquals("testMethod", result.getTests().get(0).getMethodName());
        assertEquals("PASSED", result.getTests().get(0).getState());
    }
}
