package ar.edu.utn.frc.tup.p4.sql.remote;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFixtures;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;
import ar.edu.utn.frc.tup.p4.sqlcontract.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Transport/contract tests only; actual isolated execution is tested separately against Sandbox. */
class SandboxSqlExecutionTest {
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private MockRestServiceServer server;
    private ServiceTokenClient tokens;
    private SandboxSqlExecution remote;
    private RestClient client;

    @BeforeEach
    void transport() {
        var builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
        tokens = mock(ServiceTokenClient.class);
        when(tokens.tokenForGatewayPeer(anyString(), anyString(), any(UUID.class))).thenReturn("fixture-token");
        remote = adapter(true);
    }

    private SandboxSqlExecution adapter(boolean enabled) {
        return new SandboxSqlExecution(client, tokens, new SandboxClientProperties(), SqlTestProperties.enabled(),
                new SqlSandboxProperties(enabled, "/api/sandbox/sql/operations", 1000, 50));
    }

    private SqlOperationInput completed(Function<SqlOperationInput, Object> body, SqlOperationResult.Status status) {
        AtomicReference<SqlOperationInput> captured = new AtomicReference<>();
        server.expect(method(HttpMethod.POST)).andRespond(request -> {
            var input = SqlJson.MAPPER.readValue(((MockClientHttpRequest) request).getBodyAsString(), SqlOperationInput.class);
            captured.set(input);
            var result = new SqlOperationResult(1, input.operationId(), input.engineVersion(), input.exerciseSnapshot(), input.responseSnapshot(),
                    status, SqlJson.MAPPER.valueToTree(body.apply(input)));
            return withSuccess(SqlJson.MAPPER.writeValueAsString(Map.of("operation_id", input.operationId(),
                    "state", "COMPLETED", "result", result)), MediaType.APPLICATION_JSON).createResponse(request);
        });
        return captured.get();
    }

    @Test
    void previewSendsOnlyVisibleMaterialAndPreservesThePublicResultShape() {
        completed(input -> {
            assertThat(input.operation()).isEqualTo(SqlOperation.PREVIEW);
            assertThat(input.material().path("datasets")).hasSize(1);
            assertThat(input.material().hasNonNull("reference")).isFalse();
            assertThat(input.contextId()).isEqualTo("attempt:version");
            return Map.of("run", Map.of("status", "OK", "columns", List.of("value"), "rows", List.of(List.of(13)),
                    "row_count", 1, "truncated", false, "duration_ms", 4));
        }, SqlOperationResult.Status.COMPLETED);
        var result = remote.preview("attempt:version", SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql(),
                "SELECT 13 AS value", ORGANIZATION);
        assertThat(result.status()).isEqualTo("OK");
        assertThat(result.rowCount()).isEqualTo(1);
        server.verify();
    }

    @Test
    void disabledOrFailedSandboxNeverFallsBackToLocalSql() {
        var key = SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql();
        assertThatThrownBy(() -> adapter(false).preview("attempt:version", key, "SELECT 1", ORGANIZATION))
                .isInstanceOf(SqlUnavailableException.class);
        verifyNoInteractions(tokens);
        server.expect(method(HttpMethod.POST)).andRespond(withServerError());
        server.expect(method(HttpMethod.DELETE)).andRespond(withNoContent());
        assertThatThrownBy(() -> remote.grade("frozen-attempt:version", key, key.reference(), ORGANIZATION))
                .isInstanceOf(SqlUnavailableException.class);
        server.verify();
    }

    @Test
    void referenceFailureCannotBecomeAStudentZeroAndCertificationRemainsTeacherOnly() {
        var key = SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql();
        completed(input -> Map.of("problems", List.of("reference failed")), SqlOperationResult.Status.REFERENCE_INVALID);
        assertThat(remote.certify(key, ORGANIZATION)).containsExactly("reference failed");
        server.reset();
        completed(input -> Map.of("problems", List.of("reference failed")), SqlOperationResult.Status.REFERENCE_INVALID);
        assertThatThrownBy(() -> remote.grade("attempt:version", key, key.reference(), ORGANIZATION))
                .isInstanceOf(SqlUnavailableException.class);
        server.verify();
    }

    @Test
    void incompleteOrPrivacyViolatingReportsCannotBePublishedAsGrades() {
        var key = SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql();
        completed(input -> Map.of("items", List.of()), SqlOperationResult.Status.COMPLETED);
        server.expect(method(HttpMethod.DELETE)).andRespond(withNoContent());
        assertThatThrownBy(() -> remote.grade("attempt:version", key, key.reference(), ORGANIZATION))
                .isInstanceOf(SqlUnavailableException.class);
        server.verify();
    }

    @Test
    void rowByteLimitIsAnExplicitVisibleErrorRatherThanAnInfrastructureGrade() {
        completed(input -> Map.of("message", "limit exceeded"), SqlOperationResult.Status.LIMIT_EXCEEDED);
        var result = remote.preview("attempt:version", SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql(), "SELECT 1",
                ORGANIZATION);
        assertThat(result.status()).isEqualTo("ERROR");
        assertThat(result.error().kind()).isEqualTo("SCRIPT_ERROR");
        assertThat(result.error().message()).contains("limit");
        server.verify();
    }

    @Test
    void tenantOperationWithoutAnOrganizationFailsBeforeAnyPeerCall() {
        assertThatThrownBy(() -> remote.certify(SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql(), null))
                .isInstanceOf(SqlUnavailableException.class);
        verifyNoInteractions(tokens);
        server.verify();
    }
}
