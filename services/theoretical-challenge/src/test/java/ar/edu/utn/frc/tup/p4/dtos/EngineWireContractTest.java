package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptStartedResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.ContentExistsResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.StartAttemptRequest;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Las rutas que llama el motor (G09) por el gateway, sin el interceptor del front:
 * se fija el juego exacto de claves que tiene que leer y mandar despues del cambio
 * a snake_case. Si este test cambia, el motor tiene que cambiar en la misma ventana.
 */
class EngineWireContractTest {

    private static final UUID ATTEMPT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID CHALLENGE = UUID.fromString("8f14e45f-ceea-467a-9a36-dedd4b3b7e11");
    private static final Instant WHEN = Instant.parse("2026-09-27T15:00:00Z");

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void theOpeningIsReadFromSnakeCaseKeys() {
        final StartAttemptRequest request = mapper.readValue("""
                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "7",
                 "closes_at": "2026-09-27T15:00:00Z", "correction_deadline_hours": 72}
                """.formatted(ATTEMPT, CHALLENGE), StartAttemptRequest.class);

        assertThat(request).isEqualTo(new StartAttemptRequest(ATTEMPT, CHALLENGE, "7", WHEN, 72));
    }

    @Test
    void theOpeningReadsTheCorrectionDeadlineFromItsSnakeCaseKey() {
        // HU82 (#7975): el plazo de correccion que manda el motor al abrir, pedido 1 al G09.
        final StartAttemptRequest request = mapper.readValue("""
                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "7",
                 "correction_deadline_hours": 72}
                """.formatted(ATTEMPT, CHALLENGE), StartAttemptRequest.class);

        assertThat(request).isEqualTo(new StartAttemptRequest(ATTEMPT, CHALLENGE, "7", null, 72));
    }

    @Test
    @DisplayName("HU102: el motor manda on_time_limit al abrir y el plazo con microsegundos, en UTC")
    void theOpeningReadsTheActionOnTimeLimitFromItsSnakeCaseKey() {
        final StartAttemptRequest request = mapper.readValue("""
                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "7",
                 "closes_at": "2026-10-15T23:07:57.123456Z", "correction_deadline_hours": 72,
                 "on_time_limit": "MARK_LATE"}
                """.formatted(ATTEMPT, CHALLENGE), StartAttemptRequest.class);

        assertThat(request).isEqualTo(new StartAttemptRequest(ATTEMPT, CHALLENGE, "7",
                Instant.parse("2026-10-15T23:07:57.123456Z"), 72, OnTimeLimit.MARK_LATE));
    }

    @Test
    @DisplayName("HU102: el status devuelve el plazo con sus microsegundos, como lo compara el motor")
    void theStatusWritesTheDeadlineWithItsMicroseconds() {
        final AttemptProvisioningStatusResponse status = new AttemptProvisioningStatusResponse(ATTEMPT, CHALLENGE, "7",
                Instant.parse("2026-10-15T23:07:57.123456Z"), false);

        assertThat(mapper.readTree(mapper.writeValueAsString(status)).path("closes_at").asText())
                .isEqualTo("2026-10-15T23:07:57.123456Z");
    }

    @Test
    void theOldCamelCaseOpeningLeavesEveryRequiredFieldEmpty() {
        // Spring ignora las claves desconocidas: el motor viejo recibe un 400 de validacion.
        final StartAttemptRequest request = mapper.readValue("""
                {"attemptId": "%s", "theoreticalChallengeId": "%s", "studentId": "7"}
                """.formatted(ATTEMPT, CHALLENGE), StartAttemptRequest.class);

        assertThat(request).isEqualTo(new StartAttemptRequest(null, null, null, null, null, null));
    }

    @Test
    void theEngineResponsesUseExactlyTheSnakeCaseKeys() {
        assertThat(keys(AttemptStartedResponse.started(ATTEMPT, CHALLENGE)))
                .containsExactlyInAnyOrder("attempt_id", "theoretical_challenge_id", "status");
        assertThat(keys(new AttemptProvisioningStatusResponse(ATTEMPT, CHALLENGE, "7", WHEN, false)))
                .containsExactlyInAnyOrder("attempt_id", "theoretical_challenge_id", "student_id", "closes_at",
                        "finalized");
        assertThat(keys(new ContentExistsResponse(CHALLENGE, true)))
                .containsExactlyInAnyOrder("challenge_id", "content_exists");
        assertThat(keys(new AttemptFinalizedResponse(ATTEMPT, true, WHEN, true)))
                .containsExactlyInAnyOrder("attempt_id", "finalized", "submission_datetime",
                        "awaiting_manual_correction");
        // HU54 (contrato v0.4 §5.3): los tres de HU68 mas la revision y su ultima rectificacion. El motor
        // ignora los que todavia no lee, asi que agregarlos no lo rompe.
        assertThat(keys(new AttemptCorrectionResponse(ATTEMPT, "COMPLETED", BigDecimal.ONE, 1, null, null, null, null)))
                .containsExactlyInAnyOrder("attempt_id", "status", "quality", "grade_revision", "audit_id",
                        "rectified_at", "reason", "performed_by_user_id");
    }

    @Test
    void theMarketplaceCopyIsReadFromTheKeysOfTheEngineClient() {
        // HU89: las claves de TheoreticalContentCopyRequest del motor (PR #193 del G09, issue #82).
        final UUID professor = UUID.fromString("b6a1b4c3-0000-0000-8000-000000000001");
        final ContentCopyRequest request = mapper.readValue("""
                {"source_revision": "sha256:abc", "new_challenge_id": "%s", "target_professor_id": "%s"}
                """.formatted(CHALLENGE, professor), ContentCopyRequest.class);

        assertThat(request).isEqualTo(new ContentCopyRequest("sha256:abc", CHALLENGE, professor));
    }

    @Test
    void theMarketplaceResponsesUseExactlyTheKeysTheEngineReads() {
        // HU89: TheoreticalContentCopyResponse.confirms del motor lee challenge_id y author_id.
        assertThat(keys(new ContentCopyResponse(CHALLENGE, ATTEMPT, "7")))
                .containsExactlyInAnyOrder("challenge_id", "content_id", "author_id");
        assertThat(keys(new ContentDescriptorResponse(CHALLENGE, ATTEMPT, "sha256:abc", BigDecimal.TEN,
                CorrectionMode.IMMEDIATE, 100, QuizMode.STANDARD, PresentationMode.CLASSIC, NavigationMode.FREE,
                LevelKind.WALKWAY, List.of(), false, List.of())))
                .containsExactlyInAnyOrder("challenge_id", "content_id", "source_revision", "total_points",
                        "correction", "grade_scale", "quiz_mode", "presentation_mode", "navigation", "level_kind",
                        "questions", "shuffle_questions");
    }

    private List<String> keys(final Object body) {
        final JsonNode tree = mapper.valueToTree(body);
        final List<String> names = new ArrayList<>();
        tree.propertyNames().forEach(names::add);
        return names;
    }
}
