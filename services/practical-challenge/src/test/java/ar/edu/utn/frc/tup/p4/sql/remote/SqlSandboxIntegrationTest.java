package ar.edu.utn.frc.tup.p4.sql.remote;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFixtures;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Real Practical adapter to Sandbox HTTP/queue/worker/image; only Gateway identity is supplied by the harness. */
@EnabledIfSystemProperty(named = "sandbox.sql.integration", matches = "true")
class SqlSandboxIntegrationTest {
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Test
    void existingExercisesWorkThroughTheActualTwoServiceBoundary() throws Exception {
        int port = Integer.parseInt(Files.readString(Path.of(System.getProperty("sandbox.sql.port.file"))).trim());
        RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + port)
                .defaultHeader("X-Principal-Type", "service").defaultHeader("X-Service-Id", "sql-it-practical")
                .defaultHeader("X-Service-Scopes", "MS,sandbox.executions.use").build();
        ServiceTokenClient tokens = mock(ServiceTokenClient.class);
        when(tokens.tokenForGatewayPeer(anyString(), anyString(), any(UUID.class)))
                .thenReturn("local-integration-identity");
        SandboxSqlExecution remote = new SandboxSqlExecution(client, tokens, new SandboxClientProperties(),
                SqlTestProperties.enabled(), new SqlSandboxProperties(true, "/api/sandbox/sql/operations", 30_000, 100));
        assertThat(remote.available()).isTrue();
        for (String exercise : new String[] {SqlFixtures.QUERY_JOIN, SqlFixtures.DML_UPDATE, SqlFixtures.DDL_CREATE_TABLE}) {
            var key = SqlFixtures.key(exercise).sql();
            assertThat(remote.certify(key, ORGANIZATION)).as(exercise).isEmpty();
            assertThat(remote.tables("version-" + exercise, key, ORGANIZATION)).as(exercise).isNotEmpty();
            var preview = remote.preview("attempt-" + exercise, key, key.reference(), ORGANIZATION);
            assertThat(preview.status()).as(exercise).isEqualTo("OK");
            var grades = remote.grade("frozen-attempt-" + exercise + ":version-1", key, key.reference(), ORGANIZATION);
            assertThat(grades).as(exercise).hasSize(key.datasets().size()).allMatch(item -> item.correct());
            for (var hidden : grades.subList(1, grades.size())) {
                assertThat(hidden.feedback().expected()).isNull();
                assertThat(hidden.feedback().actual()).isNull();
                assertThat(hidden.feedback().params()).isEmpty();
            }
            // Same frozen operation is read idempotently, not regenerated from mutable challenge state.
            assertThat(remote.grade("frozen-attempt-" + exercise + ":version-1", key, key.reference(), ORGANIZATION))
                    .isEqualTo(grades);
        }
        var key = SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql();
        var wrong = remote.grade("frozen-incorrect:version-1", key, "SELECT 'wrong' AS employee", ORGANIZATION);
        assertThat(wrong).anyMatch(item -> !item.correct());
        assertThat(wrong.get(0).feedback().verdict()).isEqualTo(SqlDatasetFeedback.Verdict.DIFFERS);
    }
}
