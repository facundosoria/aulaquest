package ar.edu.utn.frc.tup.p4.sql.engine;

import ar.edu.utn.frc.tup.p4.sql.remote.SandboxSqlExecution;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

/** SQL capability health, independent of Practical's persistence JDBC and other challenge types. */
@Component("sqlExecution")
@SuppressWarnings("PMD.CommentSize")
public final class SqlExecutionHealthIndicator implements HealthIndicator {
    /** Preserve the existing non-global-fatal capability degradation state. */
    public static final Status DEGRADED = new Status("DEGRADED");
    /** Cached remote readiness; it never executes a probe SQL query. */
    private final SandboxSqlExecution remote;
    /** Academic feature gate. */
    private final SqlProperties properties;

    /** Creates the remote capability health component.
     * @param executor remote SQL adapter
     * @param settings SQL feature settings
     */
    public SqlExecutionHealthIndicator(SandboxSqlExecution executor, SqlProperties settings) {
        remote = executor;
        properties = settings;
    }

    @Override
    public Health health() {
        boolean available = properties.enabled() && remote.available();
        Health.Builder health = !properties.enabled() || available ? Health.up() : Health.status(DEGRADED);
        return health.withDetail("enabled", properties.enabled()).withDetail("remote_available", available)
                .withDetail("local_execution", false).build();
    }
}
