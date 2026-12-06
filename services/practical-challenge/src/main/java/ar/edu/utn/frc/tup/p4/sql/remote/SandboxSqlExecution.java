package ar.edu.utn.frc.tup.p4.sql.remote;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.sql.application.SqlExecutionPort;
import ar.edu.utn.frc.tup.p4.sql.application.SqlGrader;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlError;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlErrorCode;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlExecutionLimits;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlJson;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlOperation;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlOperationInput;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlOperationResult;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlReportGuard;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlCancelVisible;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;

/** Synchronous public compatibility over durable remote operations; no local fallback. */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class SandboxSqlExecution implements SqlExecutionPort {
    /** Health probes reuse the last capability observation for this many seconds. */
    private static final long CAPABILITY_CACHE_SECONDS = 5;
    /** Bounded authenticated peer transport. */
    private final SqlSandboxTransport transport;
    /** SQL limits. */
    private final SqlProperties limits;
    /** Rollout and wait settings. */
    private final SqlSandboxProperties remote;
    /** Capability cache: health probes do not execute SQL or probe on every render. */
    private volatile long capabilityExpires;
    /** Last observed worker availability. */
    private volatile boolean capabilityAvailable;

    /** Creates the remote-only adapter.
     * @param gatewayRestClient existing gateway transport
     * @param tokenClient M2M provider
     * @param sandboxPeer existing Sandbox identity contract
     * @param sqlLimits SQL policy settings
     * @param settings rollout and bounded polling
     */
    public SandboxSqlExecution(RestClient gatewayRestClient, ServiceTokenClient tokenClient,
            SandboxClientProperties sandboxPeer, SqlProperties sqlLimits, SqlSandboxProperties settings) {
        transport = new SqlSandboxTransport(gatewayRestClient, tokenClient, sandboxPeer);
        limits = sqlLimits;
        remote = settings;
    }

    /** Cached readiness of the configured remote capability.
     * @return whether Sandbox has a live compatible worker
     */
    public boolean available() {
        if (!remote.enabled()) {
            return false;
        }
        if (System.nanoTime() < capabilityExpires) {
            return capabilityAvailable;
        }
        try {
            JsonNode capability = transport.send(HttpMethod.GET, remote.path() + "/capability", null, null);
            capabilityAvailable = capability.path("available").asBoolean()
                    && SqlOperationInput.ENGINE_VERSION.equals(capability.path("engine_version").asText());
        } catch (RuntimeException unavailable) {
            capabilityAvailable = false;
        }
        capabilityExpires = System.nanoTime() + TimeUnit.SECONDS.toNanos(CAPABILITY_CACHE_SECONDS);
        return capabilityAvailable;
    }

    @Override
    public List<String> certify(SqlAnswerKey key) {
        return certify(key, currentOrganization());
    }

    @Override
    public List<String> certify(SqlAnswerKey key, UUID organizationId) {
        SqlOperationInput input = input(SqlOperation.CERTIFY, "certify", key, null);
        SqlOperationResult result = execute(input, organizationId);
        if (result.status() != SqlOperationResult.Status.COMPLETED
                && result.status() != SqlOperationResult.Status.REFERENCE_INVALID) {
            throw unavailable();
        }
        SqlRemoteBody body = body(result);
        if (body.problems() == null || result.status() == SqlOperationResult.Status.REFERENCE_INVALID && body.problems().isEmpty()) {
            throw unavailable();
        }
        return List.copyOf(body.problems());
    }

    @Override
    public List<SqlTableView> tables(String version, SqlAnswerKey key) {
        return tables(version, key, currentOrganization());
    }

    @Override
    public List<SqlTableView> tables(String version, SqlAnswerKey key, UUID organizationId) {
        SqlRemoteBody result = completed(execute(input(SqlOperation.PREVIEW, "catalog:" + version, key, null),
                organizationId));
        if (result.tables() == null) {
            throw unavailable();
        }
        return List.copyOf(result.tables());
    }

    @Override
    public SqlRunResponse preview(String context, SqlAnswerKey key, String script) {
        return preview(context, key, script, currentOrganization());
    }

    @Override
    public SqlRunResponse preview(String context, SqlAnswerKey key, String script, UUID organizationId) {
        SqlOperationResult report;
        try {
            report = execute(input(SqlOperation.PREVIEW, context, key, script), organizationId);
        } catch (TrialCancelled stopped) {
            return new SqlRunResponse(SqlRunResponse.ERROR, null, null, null, null, 0,
                    SqlRunResponse.RunError.of("SCRIPT_ERROR", stopped.getMessage(),
                            SqlError.of(SqlErrorCode.UNKNOWN)));
        }
        if (report.status() == SqlOperationResult.Status.LIMIT_EXCEEDED) {
            return new SqlRunResponse(SqlRunResponse.ERROR, null, null, null, null, 0,
                    SqlRunResponse.RunError.of("SCRIPT_ERROR", "SQL output exceeded the execution limit",
                            SqlError.of(SqlErrorCode.UNKNOWN)));
        }
        SqlRemoteBody result = completed(report);
        if (result.run() == null) {
            throw unavailable();
        }
        return result.run();
    }

    @Override
    public List<SqlGrader.Item> grade(String context, SqlAnswerKey key, String script) {
        return grade(context, key, script, currentOrganization());
    }

    @Override
    public List<SqlGrader.Item> grade(String context, SqlAnswerKey key, String script, UUID organizationId) {
        SqlRemoteBody result = completed(execute(input(SqlOperation.GRADE, context, key,
                script == null ? "" : script), organizationId));
        if (result.items() == null || result.items().size() != key.datasets().size()) {
            throw unavailable();
        }
        List<SqlGrader.Item> items = new ArrayList<>();
        for (int index = 0; index < key.datasets().size(); index++) {
            SqlRemoteBody.Item item = result.items().get(index);
            items.add(validatedItem(key, index, item));
        }
        return List.copyOf(items);
    }

    private static SqlGrader.Item validatedItem(SqlAnswerKey key, int index, SqlRemoteBody.Item item) {
            SqlDatasetFeedback feedback = item.feedback();
            if (!key.datasets().get(index).id().equals(item.datasetId()) || feedback == null
                    || item.correct() != (feedback.verdict() == SqlDatasetFeedback.Verdict.MATCH)
                    || index > 0 && (feedback.expected() != null || feedback.actual() != null || !feedback.params().isEmpty())) {
                throw unavailable();
            }
            if (index > 0) {
                feedback = item.correct() ? SqlDatasetFeedback.match()
                        : feedback.verdict() == SqlDatasetFeedback.Verdict.DIFFERS
                        ? SqlDatasetFeedback.hiddenDiffers("Your result differs on a hidden dataset")
                        : SqlDatasetFeedback.hiddenError("The script failed on a hidden dataset");
            }
            return new SqlGrader.Item(item.datasetId(), item.correct(), feedback);
    }

    @Override
    public void cancelVisible(String context) {
        cancelVisible(context, currentOrganization());
    }

    @Override
    public void cancelVisible(String context, UUID organizationId) {
        if (!remote.enabled()) {
            throw unavailable();
        }
        transport.send(HttpMethod.POST, remote.path() + "/cancel-visible",
                SqlJson.MAPPER.writeValueAsBytes(new SqlCancelVisible(context)), organizationId);
    }

    /** A visible stop, distinct from failure of the remote infrastructure. */
    private static final class TrialCancelled extends RuntimeException {
        /** Serialization identity. */
        private static final long serialVersionUID = 1L;
        TrialCancelled() {
            super("SQL trial run cancelled");
        }
    }

    private SqlOperationInput input(SqlOperation purpose, String context, SqlAnswerKey key, String answer) {
        SqlAnswerKey material = purpose == SqlOperation.PREVIEW
                ? new SqlAnswerKey(key.kind(), key.schema(), List.of(key.visibleDataset()), null, key.verifyQuery(), key.compare()) : key;
        String snapshot = SqlJson.digest(SqlJson.MAPPER.writeValueAsString(material));
        String response = SqlJson.digest(answer == null ? "<catalog-or-certification>" : answer);
        long statement = limits.timeoutMs();
        SqlExecutionLimits executionLimits = new SqlExecutionLimits(statement,
                Math.min(SqlExecutionLimits.MAX_WORK_MS, statement * 2), limits.gradingBudgetMs(),
                purpose == SqlOperation.PREVIEW ? limits.maxRunRows() : limits.maxGradingRows(),
                limits.maxCells(), limits.maxValueChars());
        UUID id = purpose == SqlOperation.PREVIEW && answer != null ? UUID.randomUUID()
                : UUID.nameUUIDFromBytes((purpose + ":" + context + ":" + snapshot + ":" + response
                        + ":" + SqlOperationInput.ENGINE_VERSION + ":" + SqlJson.MAPPER.writeValueAsString(executionLimits))
                        .getBytes(StandardCharsets.UTF_8));
        return new SqlOperationInput(SqlOperationInput.VERSION, id, purpose, snapshot, response, context,
                SqlOperationInput.ENGINE_VERSION, SqlJson.MAPPER.valueToTree(material), answer,
                executionLimits);
    }

    @SuppressWarnings("PMD.PreserveStackTrace") // Do not propagate private peer diagnostics.
    private SqlOperationResult execute(SqlOperationInput input, UUID organizationId) {
        if (!remote.enabled()) {
            throw unavailable();
        }
        boolean complete = false;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(remote.waitTimeoutMs());
        try {
            JsonNode view = transport.send(HttpMethod.POST, remote.path(), SqlJson.MAPPER.writeValueAsBytes(input),
                    organizationId);
            boolean reusable = input.operation() != SqlOperation.PREVIEW || input.answer() == null;
            if (reusable && List.of("FAILED", "CANCELLED").contains(view.path("state").asText())) {
                view = transport.send(HttpMethod.POST, path(input) + "/retry", null, organizationId);
            }
            SqlOperationResult result = await(input, view, deadline, organizationId);
            complete = true;
            return result;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (RestClientException | IllegalArgumentException | IllegalStateException
                | tools.jackson.core.JacksonException failed) {
            throw unavailable();
        } finally {
            if (!complete) {
                cancel(input, organizationId);
            }
        }
    }

    private SqlOperationResult await(SqlOperationInput input, JsonNode initial, long deadline,
            UUID organizationId) throws InterruptedException {
        JsonNode view = initial;
            while (System.nanoTime() < deadline) {
                if (!input.operationId().toString().equals(view.path("operation_id").asText())) {
                    throw unavailable();
                }
                String state = view.path("state").asText();
                if ("CANCELLED".equals(state) && input.operation() == SqlOperation.PREVIEW) {
                    throw new TrialCancelled();
                }
                if (SqlOperationResult.Status.COMPLETED.name().equals(state)) {
                    SqlOperationResult result = SqlJson.MAPPER.treeToValue(view.get("result"), SqlOperationResult.class);
                    SqlReportGuard.requireValid(input, result);

                    return result;
                }
                if (!List.of("QUEUED", "RUNNING").contains(state)) {
                    throw unavailable();
                }
                Thread.sleep(remote.pollIntervalMs());
                view = transport.send(HttpMethod.GET, path(input), null, organizationId);
            }
            throw unavailable();
    }

    private String path(SqlOperationInput input) {
        return remote.path() + "/" + input.operationId();
    }

    private void cancel(SqlOperationInput input, UUID organizationId) {
        try {
            transport.send(HttpMethod.DELETE, path(input), null, organizationId);
        } catch (RuntimeException unavailable) {
            capabilityExpires = 0; // Independent deadlines and fenced recovery bound disconnected work.
        }
    }

    private static UUID currentOrganization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            try {
                return UUID.fromString(attributes.getRequest().getHeader(IdentityHeaders.ORGANIZATION_ID));
            } catch (IllegalArgumentException | NullPointerException invalid) {
                throw new IllegalStateException("A valid X-Organization-Id is required for Sandbox calls", invalid);
            }
        }
        throw new IllegalStateException("An organization is required for Sandbox calls");
    }

    private static SqlRemoteBody completed(SqlOperationResult result) {
        if (result.status() != SqlOperationResult.Status.COMPLETED) {
            throw unavailable();
        }
        return body(result);
    }

    @SuppressWarnings("PMD.PreserveStackTrace") // Malformed private evidence must not enter public errors.
    private static SqlRemoteBody body(SqlOperationResult result) {
        try {
            return SqlJson.MAPPER.treeToValue(result.body(), SqlRemoteBody.class);
        } catch (tools.jackson.core.JacksonException corrupt) {
            throw unavailable();
        }
    }

    private static SqlUnavailableException unavailable() {
        return new SqlUnavailableException("Remote SQL execution is unavailable or did not produce complete evidence");
    }
}
