package ar.edu.utn.frc.tup.p4.engine.kafka;

import java.util.Locale;

/**
 * Answer shape of {@code GET /api/sandbox/executions/{id}}, chosen with
 * {@code app.engine.sandbox-client.result-schema}: the grading-job answer of
 * repository-referenced runs (default), or the legacy {@code v1} and
 * {@code v2}. An unknown non-blank value is rejected at startup (see
 * {@link SandboxClientProperties}).
 */
public enum ResultSchema {

    /**
     * Legacy raw result: {@code result.exit_code} plus JUnit reports.
     */
    V1,

    /**
     * Normalized camelCase result: {@code schemaVersion}, {@code compiled},
     * {@code state}.
     */
    V2,

    /**
     * Grading-job answer for repository references: {@code score},
     * {@code suites}, {@code tests}.
     */
    GRADING_JOB;

    /**
     * Reads the configured value; an unknown non-blank one is rejected.
     * @param configured the value of {@code result-schema}, may be null
     * @return the schema to read
     * @throws IllegalArgumentException if a non-blank value is not recognized
     */
    public static ResultSchema of(String configured) {
        if (configured == null || configured.isBlank()) {
            return GRADING_JOB;
        }
        String normalized = configured.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "v1" -> V1;
            case "v2" -> V2;
            case "grading-job" -> GRADING_JOB;
            default -> throw new IllegalArgumentException("Unknown value '" + configured
                    + "' for app.engine.sandbox-client.result-schema; use grading-job, v1 or v2");
        };
    }
}
