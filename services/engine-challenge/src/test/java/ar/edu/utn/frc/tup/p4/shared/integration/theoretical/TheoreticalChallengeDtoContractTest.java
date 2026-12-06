package ar.edu.utn.frc.tup.p4.shared.integration.theoretical;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.fixtures.TheoreticalTestFixtures;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentExistsResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pruebas unitarias y de contrato de serialización para los DTOs de integración con Tema 04.
 */
class TheoreticalChallengeDtoContractTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Nested
    @DisplayName("G09-HU18 Task #7045: TheoreticalAttemptCreationRequest Contract Tests")
    class CreationRequestTests {

        @Test
        @DisplayName("Serializes to snake_case wire fields matching Tema 04 expectations including correction_deadline_hours")
        void serializesToSnakeCaseWireFormat() throws JsonProcessingException {
            UUID attemptId = UUID.fromString("11111111-1111-1111-1111-111111111111");
            UUID challengeId = UUID.fromString("22222222-2222-2222-2222-222222222222");
            String studentId = "student-123";
            Instant closesAt = Instant.parse("2026-10-10T18:00:00Z");

            TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                    attemptId, challengeId, studentId, closesAt, 72, "SUBMIT");

            String json = objectMapper.writeValueAsString(request);
            JsonNode tree = objectMapper.readTree(json);

            assertThat(tree.get("attempt_id").asText()).isEqualTo("11111111-1111-1111-1111-111111111111");
            assertThat(tree.get("theoretical_challenge_id").asText()).isEqualTo("22222222-2222-2222-2222-222222222222");
            assertThat(tree.get("student_id").asText()).isEqualTo("student-123");
            assertThat(tree.get("closes_at").asText()).isEqualTo("2026-10-10T18:00:00Z");
            assertThat(tree.get("correction_deadline_hours").asInt()).isEqualTo(72);
            assertThat(tree.get("on_time_limit").asText()).isEqualTo("SUBMIT");
        }

        @Test
        @DisplayName("Deserializes properly and supports null optional deadline and deadline hours")
        void deserializesWithNullDeadline() throws JsonProcessingException {
            String json = """
                    {
                      "attempt_id": "11111111-1111-1111-1111-111111111111",
                      "theoretical_challenge_id": "22222222-2222-2222-2222-222222222222",
                      "student_id": "student-abc",
                      "closes_at": null,
                      "correction_deadline_hours": 72
                    }
                    """;

            TheoreticalAttemptCreationRequest request = objectMapper.readValue(json, TheoreticalAttemptCreationRequest.class);

            assertThat(request.attemptId()).isEqualTo(UUID.fromString("11111111-1111-1111-1111-111111111111"));
            assertThat(request.theoreticalChallengeId()).isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
            assertThat(request.studentId()).isEqualTo("student-abc");
            assertThat(request.closesAt()).isNull();
            assertThat(request.correctionDeadlineHours()).isEqualTo(72);
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7045: TheoreticalAttemptCreationResponse Contract Tests")
    class CreationResponseTests {

        @Test
        @DisplayName("Deserializes creation response and ignores unexpected additional fields")
        void deserializesAndIgnoresExtraFields() throws JsonProcessingException {
            String json = """
                    {
                      "attempt_id": "11111111-1111-1111-1111-111111111111",
                      "theoretical_challenge_id": "22222222-2222-2222-2222-222222222222",
                      "status": "OPEN",
                      "extra_metadata": "some_value"
                    }
                    """;

            TheoreticalAttemptCreationResponse response = objectMapper.readValue(json,
                    TheoreticalAttemptCreationResponse.class);

            assertThat(response.attemptId()).isEqualTo(UUID.fromString("11111111-1111-1111-1111-111111111111"));
            assertThat(response.theoreticalChallengeId()).isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
            assertThat(response.status()).isEqualTo("OPEN");
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7045: TheoreticalAttemptFinalizedResponse Contract Tests")
    class FinalizedResponseTests {

        @Test
        @DisplayName("Deserializes finalized response with timestamp and boolean flag")
        void deserializesFinalizedTimestamp() throws JsonProcessingException {
            String json = """
                    {
                      "attempt_id": "11111111-1111-1111-1111-111111111111",
                      "finalized": true,
                      "submission_datetime": "2026-10-06T15:30:00Z"
                    }
                    """;

            TheoreticalAttemptFinalizedResponse response = objectMapper.readValue(json,
                    TheoreticalAttemptFinalizedResponse.class);

            assertThat(response.attemptId()).isEqualTo(UUID.fromString("11111111-1111-1111-1111-111111111111"));
            assertThat(response.finalized()).isTrue();
            assertThat(response.submissionDatetime()).isEqualTo(Instant.parse("2026-10-06T15:30:00Z"));
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7045: TheoreticalCorrectionResponse Contract Tests")
    class CorrectionResponseTests {

        @Test
        @DisplayName("Deserializes grade with exact decimal scale and precision preservation")
        void deserializesGradeWithScalePreservation() throws JsonProcessingException {
            String json = """
                    {
                      "attempt_id": "11111111-1111-1111-1111-111111111111",
                      "status": "COMPLETED",
                      "quality": 85.50
                    }
                    """;

            TheoreticalCorrectionResponse response = objectMapper.readValue(json, TheoreticalCorrectionResponse.class);

            assertThat(response.attemptId()).isEqualTo(UUID.fromString("11111111-1111-1111-1111-111111111111"));
            assertThat(response.status()).isEqualTo("COMPLETED");
            assertThat(response.quality()).isEqualByComparingTo(new BigDecimal("85.50"));
        }

        @Test
        @DisplayName("Deserializes pending manual correction with null quality score")
        void deserializesPendingManualWithNullQuality() throws JsonProcessingException {
            String json = """
                    {
                      "attempt_id": "11111111-1111-1111-1111-111111111111",
                      "status": "PENDING_MANUAL_REVIEW",
                      "quality": null
                    }
                    """;

            TheoreticalCorrectionResponse response = objectMapper.readValue(json, TheoreticalCorrectionResponse.class);

            assertThat(response.attemptId()).isEqualTo(UUID.fromString("11111111-1111-1111-1111-111111111111"));
            assertThat(response.status()).isEqualTo("PENDING_MANUAL_REVIEW");
            assertThat(response.quality()).isNull();
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7045: TheoreticalContentExistsResponse Contract Tests")
    class ContentExistsResponseTests {

        @Test
        @DisplayName("Deserializes content exists flag and challenge identity")
        void deserializesContentExists() throws JsonProcessingException {
            String json = """
                    {
                      "challenge_id": "22222222-2222-2222-2222-222222222222",
                      "content_exists": true
                    }
                    """;

            TheoreticalContentExistsResponse response = objectMapper.readValue(json,
                    TheoreticalContentExistsResponse.class);

            assertThat(response.challengeId()).isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
            assertThat(response.contentExists()).isTrue();
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7045: TheoreticalAttemptProvisioningStatusResponse Confirms Tests")
    class ProvisioningStatusResponseTests {

        @Test
        @DisplayName("confirms returns true when identity, student and truncated deadline match exactly")
        void confirmsReturnsTrueOnMatchingData() {
            Instant closesAt = Instant.parse("2026-10-10T18:00:00.123456789Z");
            Instant closesAtMicros = closesAt.truncatedTo(ChronoUnit.MICROS);

            TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                    TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID,
                    TheoreticalTestFixtures.DEFAULT_CHALLENGE_ID,
                    "student-123",
                    closesAt
            );

            TheoreticalAttemptProvisioningStatusResponse response = new TheoreticalAttemptProvisioningStatusResponse(
                    TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID,
                    TheoreticalTestFixtures.DEFAULT_CHALLENGE_ID,
                    "student-123",
                    closesAtMicros,
                    false
            );

            assertThat(response.confirms(request)).isTrue();
        }

        @Test
        @DisplayName("confirms returns true when deadline is null on both request and response")
        void confirmsReturnsTrueWhenDeadlineIsNull() {
            TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                    TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID,
                    TheoreticalTestFixtures.DEFAULT_CHALLENGE_ID,
                    "student-123",
                    null
            );

            TheoreticalAttemptProvisioningStatusResponse response = new TheoreticalAttemptProvisioningStatusResponse(
                    TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID,
                    TheoreticalTestFixtures.DEFAULT_CHALLENGE_ID,
                    "student-123",
                    null,
                    false
            );

            assertThat(response.confirms(request)).isTrue();
        }

        @Test
        @DisplayName("confirms returns false when attempt is already finalized")
        void confirmsReturnsFalseWhenFinalized() {
            TheoreticalAttemptCreationRequest request = TheoreticalTestFixtures.buildCreationRequest();
            TheoreticalAttemptProvisioningStatusResponse response = new TheoreticalAttemptProvisioningStatusResponse(
                    request.attemptId(), request.theoreticalChallengeId(), request.studentId(), request.closesAt(), true);

            assertThat(response.confirms(request)).isFalse();
        }

        @Test
        @DisplayName("confirms returns false when attemptId differs")
        void confirmsReturnsFalseOnAttemptIdMismatch() {
            TheoreticalAttemptCreationRequest request = TheoreticalTestFixtures.buildCreationRequest();
            TheoreticalAttemptProvisioningStatusResponse response = new TheoreticalAttemptProvisioningStatusResponse(
                    UUID.randomUUID(), request.theoreticalChallengeId(), request.studentId(), request.closesAt(), false);

            assertThat(response.confirms(request)).isFalse();
        }

        @Test
        @DisplayName("confirms returns false when challengeId differs")
        void confirmsReturnsFalseOnChallengeIdMismatch() {
            TheoreticalAttemptCreationRequest request = TheoreticalTestFixtures.buildCreationRequest();
            TheoreticalAttemptProvisioningStatusResponse response = new TheoreticalAttemptProvisioningStatusResponse(
                    request.attemptId(), UUID.randomUUID(), request.studentId(), request.closesAt(), false);

            assertThat(response.confirms(request)).isFalse();
        }

        @Test
        @DisplayName("confirms returns false when studentId differs")
        void confirmsReturnsFalseOnStudentIdMismatch() {
            TheoreticalAttemptCreationRequest request = TheoreticalTestFixtures.buildCreationRequest();
            TheoreticalAttemptProvisioningStatusResponse response = new TheoreticalAttemptProvisioningStatusResponse(
                    request.attemptId(), request.theoreticalChallengeId(), "other-student", request.closesAt(), false);

            assertThat(response.confirms(request)).isFalse();
        }

        @Test
        @DisplayName("confirms returns false when deadline differs beyond microsecond precision")
        void confirmsReturnsFalseOnDeadlineMismatch() {
            TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                    TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID,
                    TheoreticalTestFixtures.DEFAULT_CHALLENGE_ID,
                    "student-123",
                    Instant.parse("2026-10-10T18:00:00Z")
            );

            TheoreticalAttemptProvisioningStatusResponse response = new TheoreticalAttemptProvisioningStatusResponse(
                    TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID,
                    TheoreticalTestFixtures.DEFAULT_CHALLENGE_ID,
                    "student-123",
                    Instant.parse("2026-10-10T19:00:00Z"),
                    false
            );

            assertThat(response.confirms(request)).isFalse();
        }
    }
}
