package ar.edu.utn.frc.tup.p4.assessment.contract;

import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.DeadlineUploadRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.DeadlineUploadResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.ExchangeRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionLifecycleStatusResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The wire of the automatic deadline submission of a paired desktop (SES-019), independent of the shared
 * telemetry contract test: the optional exchange capability, the signed claim body and the lifecycle window and
 * receipt. The serialized bodies are the evidence: every member is snake_case and older payloads stay valid.
 * The explicit {@code @JsonProperty} declarations of these DTOs are guarded by
 * {@code ar.edu.utn.frc.tup.p4.wire.SnakeCaseContractTest}, which scans the session DTO package.
 */
@SuppressWarnings("PMD.CommentSize")
class DeadlineUploadWireContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String SHA = "a".repeat(40);

    private static final String SESSION = "5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d";

    private static final String LIFECYCLE_FIELDS = "\"session_id\":\"" + SESSION + "\",\"attempt_id\":\"attempt-1\","
            + "\"heartbeat_interval_sec\":15,\"activation_supported\":true,\"activation_required\":false,"
            + "\"accepts_late_delivery\":false";

    @Test
    void theExchangeCapabilityIsOptionalForOlderPayloads() {
        String legacy = "{\"code\":\"ABCD-EFGH\",\"device_public_key\":\"c3BraQ==\","
                + "\"install_id\":\"d9428888-122b-4a3b-8b5a-55b1e3f6a102\","
                + "\"consent\":{\"version\":\"1\",\"accepted_at\":\"2026-10-04T12:30:45Z\",\"text_hash\":\""
                + "a".repeat(64) + "\"},\"app_version\":\"1.0.0\",\"os\":\"Linux\"}";

        ExchangeRequest older = MAPPER.readValue(legacy, ExchangeRequest.class);

        assertThat(older.supportsDeadlineUpload()).isNull();
    }

    @Test
    void theExchangeCapabilityRoundTripsWhenTheDesktopSendsIt() {
        ExchangeRequest opted = new ExchangeRequest("ABCD-EFGH", "c3BraQ==",
                "d9428888-122b-4a3b-8b5a-55b1e3f6a102",
                new ExchangeRequest.Consent("1", Instant.parse("2026-10-04T12:30:45Z"), "a".repeat(64)),
                "1.0.0", "Linux", true);

        String json = MAPPER.writeValueAsString(opted);

        assertThat(MAPPER.readTree(json).get("supports_deadline_upload").booleanValue()).isTrue();
        assertThat(json).doesNotContain("supportsDeadlineUpload");
        assertThat(MAPPER.readValue(json, ExchangeRequest.class)).isEqualTo(opted);
    }

    @Test
    void theClaimBodiesUseOnlyTheSnakeCaseWireNames() throws Exception {
        DeadlineUploadRequest request = new DeadlineUploadRequest(SESSION, SHA, "2026-11-20T12:00:05Z", "c2ln");
        String requestJson = MAPPER.writeValueAsString(request);
        assertThat(MAPPER.readTree(requestJson).propertyNames())
                .containsExactlyInAnyOrder("session_id", "commit_sha", "signed_at", "signature");
        assertThat(requestJson).doesNotContain("sessionId", "commitSha", "signedAt");
        assertThat(MAPPER.readValue(requestJson, DeadlineUploadRequest.class)).isEqualTo(request);

        DeadlineUploadResponse response = new DeadlineUploadResponse(UUID.randomUUID(),
                Instant.parse("2026-11-20T12:03:00Z"));
        String responseJson = MAPPER.writeValueAsString(response);
        assertThat(MAPPER.readTree(responseJson).propertyNames())
                .containsExactlyInAnyOrder("upload_id", "upload_until");
        assertThat(responseJson).doesNotContain("uploadId", "uploadUntil");
        assertThat(MAPPER.readValue(responseJson, DeadlineUploadResponse.class)).isEqualTo(response);
    }

    @Test
    void theLifecycleOmitsTheWindowAndTheReceiptWhenTheyDoNotApply() throws Exception {
        SessionLifecycleStatusResponse status = MAPPER.readValue(
                "{" + LIFECYCLE_FIELDS + "}", SessionLifecycleStatusResponse.class);

        String json = MAPPER.writeValueAsString(status);

        assertThat(json).doesNotContain("deadline_upload_until").doesNotContain("\"submission\"");
    }

    @Test
    void theLifecycleCarriesTheWindowAndThePersistedSubmitReceipt() throws Exception {
        SessionLifecycleStatusResponse status = MAPPER.readValue("{" + LIFECYCLE_FIELDS
                + ",\"deadline_upload_until\":\"2026-11-20T12:03:00Z\","
                + "\"submission\":{\"attempt_id\":\"attempt-1\",\"submitted_sha\":\"" + SHA
                + "\",\"mode\":\"AUTO_DEADLINE\",\"frozen_at\":\"2026-11-20T12:00:00Z\",\"already_frozen\":true,"
                + "\"late\":false}}", SessionLifecycleStatusResponse.class);

        String json = MAPPER.writeValueAsString(status);
        var tree = MAPPER.readTree(json);

        assertThat(tree.get("deadline_upload_until").asText()).isEqualTo("2026-11-20T12:03:00Z");
        assertThat(tree.get("submission").propertyNames()).containsExactlyInAnyOrder("attempt_id", "submitted_sha",
                "mode", "frozen_at", "already_frozen", "late");
        assertThat(tree.get("submission").get("mode").asText()).isEqualTo("AUTO_DEADLINE");
        assertThat(json).doesNotContain("deadlineUploadUntil").doesNotContain("alreadyFrozen");
    }
}
