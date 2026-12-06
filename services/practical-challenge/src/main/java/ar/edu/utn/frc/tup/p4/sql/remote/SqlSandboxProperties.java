package ar.edu.utn.frc.tup.p4.sql.remote;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Remote execution rollout; disabling it never selects a local engine.
 * @param enabled remote SQL execution enabled
 * @param path gateway-relative operation collection
 * @param waitTimeoutMs bounded synchronous compatibility wait
 * @param pollIntervalMs delay between durable-state reads
 */
@ConfigurationProperties("app.sql.sandbox")
@SuppressWarnings("PMD.CommentSize")
public record SqlSandboxProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("/api/sandbox/sql/operations") String path,
        @DefaultValue("45000") long waitTimeoutMs,
        @DefaultValue("100") long pollIntervalMs) {
    /** Shortest synchronous compatibility window. */
    private static final long MIN_WAIT_MS = 1000;
    /** Absolute compatibility-window cap. */
    private static final long MAX_WAIT_MS = 120_000;
    /** Poll backpressure floor. */
    private static final long MIN_POLL_MS = 50;
    /** Poll interval cap. */
    private static final long MAX_POLL_MS = 1000;
    /** Validates a relative path and finite wait; there is no JDBC URL or direct caller-selected host. */
    public SqlSandboxProperties {
        if (path == null || !path.startsWith("/api/") || path.contains(":") || path.contains("..")
                || path.contains("?") || path.contains("#") || waitTimeoutMs < MIN_WAIT_MS || waitTimeoutMs > MAX_WAIT_MS
                || pollIntervalMs < MIN_POLL_MS || pollIntervalMs > MAX_POLL_MS) {
            throw new IllegalArgumentException("SQL Sandbox transport settings are invalid");
        }
    }
}
