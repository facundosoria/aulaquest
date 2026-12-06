package ar.edu.utn.frc.tup.p4.engine.kafka;

import java.io.IOException;
import java.io.InputStream;

import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the JSON copied from the Sandbox repository contract (documented
 * {@code GET /api/sandbox/executions/{id}} answers and the
 * {@code EXECUTION_COMPLETED} envelope), so the tests read what Sandbox
 * really sends instead of a hand-built object.
 */
final class SandboxContractFixtures {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String DIRECTORY = "/sandbox-contract/";

    private SandboxContractFixtures() {
        throw new AssertionError("Cannot instantiate SandboxContractFixtures");
    }

    /**
     * Reads a fixture as the raw JSON text.
     * @param name the file name under {@code sandbox-contract}
     * @return the JSON text
     */
    static String raw(String name) {
        try (InputStream in = SandboxContractFixtures.class.getResourceAsStream(DIRECTORY + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing fixture " + name);
            }
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new IllegalStateException("Unreadable fixture " + name, unreadable);
        }
    }

    /**
     * Reads a fixture the way the REST client does.
     * @param name the file name under {@code sandbox-contract}
     * @return the grading-job answer
     */
    static SandboxGradingJobPayload gradingJob(String name) {
        return JSON.readValue(raw(name), SandboxGradingJobPayload.class);
    }
}
