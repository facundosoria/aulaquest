package ar.edu.utn.frc.tup.p4.engine.kafka;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of the call that reads a finished run from the sandbox, under
 * {@code app.engine.sandbox-client}. The service token is requested for the
 * audience and scope below.
 */
@Getter
@Setter
@NoArgsConstructor
@ConfigurationProperties(prefix = "app.engine.sandbox-client")
@SuppressWarnings("PMD.CommentSize")
public class SandboxClientProperties {

    /**
     * Default of {@link #maxResponseBytes}: 4 MiB.
     */
    private static final int DEFAULT_MAX_RESPONSE_BYTES = 4 * 1024 * 1024;

    /**
     * Path of a run, relative to the gateway; {@code {executionId}} is replaced.
     */
    private String resultPath = "/api/sandbox/executions/{executionId}";

    /**
     * Path of a normalized v2 result, relative to the gateway.
     * Replaces {@code {executionId}}. Falls back to {@link #resultPath} if not set.
     */
    private String resultPathV2;

    /**
     * Service id of the sandbox, the audience of the service token.
     */
    private String audience = "sandbox-service";

    /**
     * Scope of the service token that allows reading a run.
     */
    private String scope = "sandbox.executions.use";

    /**
     * Largest body of a run the engine accepts, in bytes. A bigger answer is
     * refused without being parsed. A run carries JUnit reports in base64, so
     * the default leaves room for a few megabytes.
     */
    private int maxResponseBytes = DEFAULT_MAX_RESPONSE_BYTES;

    /**
     * Path a run is dispatched to, relative to the gateway. The path and the fields of the request are
     * confirmed by the Sandbox (06-api.md).
     */
    private String submitPath = "/api/sandbox/executions";

    /**
     * Path that asks for a new run of a failed execution, relative to the gateway;
     * {@code {executionId}} is replaced. Called with the same service token as the dispatch.
     */
    private String regradePath = "/api/sandbox/admin/executions/{executionId}/regrade";

    /**
     * Scope of the service token that allows dispatching a run.
     */
    private String submitScope = "sandbox.executions.use";

    /**
     * Path of the tests inside the test branch of the challenge template. The sandbox
     * runs the tests found there, at the commit pinned when the template was saved.
     */
    private String testsPath = "tests";

    /**
     * Result schema read from {@link #resultPath}: {@code grading-job}
     * (default, what Sandbox answers for repository references), or the
     * legacy {@code v1} and {@code v2}. See {@link ResultSchema}.
     */
    private String resultSchema = "grading-job";

    /**
     * Sets the result schema, validating it here so a configuration typo
     * fails the startup instead of every event at runtime.
     * @param configured the configured schema name
     * @throws IllegalArgumentException if it is not a known schema
     */
    public void setResultSchema(String configured) {
        ResultSchema.of(configured);
        this.resultSchema = configured;
    }

    /**
     * Gets the path for fetching the normalized v2 result, falling back to
     * the standard result path if not configured.
     * @return the path to use for v2 result fetching
     */
    public String getResultPathV2() {
        return resultPathV2 != null ? resultPathV2 : resultPath;
    }
}
