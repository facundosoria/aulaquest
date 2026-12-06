package ar.edu.utn.frc.tup.p4.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class StubSandboxExecutionClientTest {

    private final StubSandboxExecutionClient client = new StubSandboxExecutionClient();

    @Test
    void generatesAnExecutionIdForAGivenRequest() {
        SandboxExecutionRequest request = SandboxExecutionRequest.builder()
                .attemptId("attempt-1")
                .profileId("java21-junit")
                .studentId("student-1")
                .courseId(null)
                .sourceRepo("owner/attempt")
                .sourceSha("delivered-sha")
                .testsRepo("owner/template")
                .testsSha("pinned-tests-sha")
                .testsPath("tests")
                .idempotencyKey("attempt-1")
                .build();

        SandboxExecutionResult result = client.submitExecution(request);

        assertNotNull(result.getExecutionId());
        assertFalse(result.getExecutionId().isBlank());
        assertEquals(SandboxDispatchStatus.QUEUED, result.getStatus());
        assertNotNull(result.getQueuePosition());
    }
}
