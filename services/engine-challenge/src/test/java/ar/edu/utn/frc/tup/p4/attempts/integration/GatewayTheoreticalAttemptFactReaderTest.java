package ar.edu.utn.frc.tup.p4.attempts.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.fixtures.TheoreticalTestFixtures;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pruebas unitarias para GatewayTheoreticalAttemptFactReader asegurando la correcta traducción de hechos de dominio.
 */
class GatewayTheoreticalAttemptFactReaderTest {
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    private GatewayTheoreticalChallengeClient client;
    private AttemptRepository attempts;
    private GatewayTheoreticalAttemptFactReader reader;

    @BeforeEach
    void setUp() {
        client = mock(GatewayTheoreticalChallengeClient.class);
        attempts = mock(AttemptRepository.class);
        when(attempts.findById(TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID)).thenReturn(Optional.of(
                AttemptEntity.builder().id(TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID)
                        .organizationId(ORGANIZATION_ID).build()));
        reader = new GatewayTheoreticalAttemptFactReader(client, attempts);
    }

    @Test
    @DisplayName("Reports a manual wait only when Tema 04 says so for a finalized submission")
    void reportsAManualWaitOnlyWhenTema04SaysSo() {
        UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;
        Instant at = TheoreticalTestFixtures.DEFAULT_SUBMISSION_INSTANT;
        when(client.findFinalization(attemptId, ORGANIZATION_ID))
                .thenReturn(Optional.of(new TheoreticalAttemptFinalizedResponse(attemptId, true, at, true)))
                .thenReturn(Optional.of(new TheoreticalAttemptFinalizedResponse(attemptId, true, at, null)))
                .thenReturn(Optional.empty());

        assertThat(reader.isAwaitingManualCorrection(attemptId)).isTrue();
        assertThat(reader.isAwaitingManualCorrection(attemptId)).isFalse();
        assertThat(reader.isAwaitingManualCorrection(attemptId)).isFalse();
    }

    @Nested
    @DisplayName("G09-HU18 Task #7044: findSubmission Scenarios")
    class FindSubmissionTests {

        @Test
        @DisplayName("Returns submission timestamp when present in Tema 04 client response")
        void returnsSubmissionTimestampWhenPresent() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;
            Instant submissionTime = TheoreticalTestFixtures.DEFAULT_SUBMISSION_INSTANT;

            when(client.findSubmission(attemptId, ORGANIZATION_ID)).thenReturn(Optional.of(submissionTime));

            Optional<Instant> result = reader.findSubmission(attemptId);

            assertThat(result).isPresent().contains(submissionTime);
            verify(client).findSubmission(attemptId, ORGANIZATION_ID);
        }

        @Test
        @DisplayName("Returns empty optional when attempt has no submission in Tema 04")
        void returnsEmptyWhenNoSubmissionFound() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;

            when(client.findSubmission(attemptId, ORGANIZATION_ID)).thenReturn(Optional.empty());

            Optional<Instant> result = reader.findSubmission(attemptId);

            assertThat(result).isEmpty();
            verify(client).findSubmission(attemptId, ORGANIZATION_ID);
        }

        @Test
        @DisplayName("Propagates runtime exception when remote client invocation fails")
        void propagatesExceptionOnClientFailure() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;

            when(client.findSubmission(attemptId, ORGANIZATION_ID))
                    .thenThrow(new IllegalStateException("Remote connection failure"));

            assertThatThrownBy(() -> reader.findSubmission(attemptId))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Remote connection failure");
        }
    }

    @Nested
    @DisplayName("G09-HU18 Task #7044: findCorrection Scenarios")
    class FindCorrectionTests {

        @Test
        @DisplayName("Translates completed theoretical correction response to domain CorrectionFact")
        void translatesCompletedCorrectionToDomainFact() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;
            BigDecimal grade = TheoreticalTestFixtures.PASSING_GRADE;
            TheoreticalCorrectionResponse response = new TheoreticalCorrectionResponse(attemptId, "COMPLETED", grade);

            when(client.findCorrection(attemptId, ORGANIZATION_ID)).thenReturn(Optional.of(response));

            Optional<CorrectionFact> fact = reader.findCorrection(attemptId);

            assertThat(fact).isPresent();
            assertThat(fact.get().status()).isEqualTo("COMPLETED");
            assertThat(fact.get().quality()).isEqualTo(grade);
            verify(client).findCorrection(attemptId, ORGANIZATION_ID);
        }

        @Test
        @DisplayName("Translates pending manual review correction preserving null quality score")
        void translatesPendingManualReviewPreservingNullQuality() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;
            TheoreticalCorrectionResponse response = new TheoreticalCorrectionResponse(
                    attemptId, "PENDING_MANUAL_REVIEW", null);

            when(client.findCorrection(attemptId, ORGANIZATION_ID)).thenReturn(Optional.of(response));

            Optional<CorrectionFact> fact = reader.findCorrection(attemptId);

            assertThat(fact).isPresent();
            assertThat(fact.get().status()).isEqualTo("PENDING_MANUAL_REVIEW");
            assertThat(fact.get().quality()).isNull();
            verify(client).findCorrection(attemptId, ORGANIZATION_ID);
        }

        @Test
        @DisplayName("Returns empty optional when attempt has no correction available")
        void returnsEmptyWhenNoCorrectionAvailable() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;

            when(client.findCorrection(attemptId, ORGANIZATION_ID)).thenReturn(Optional.empty());

            Optional<CorrectionFact> fact = reader.findCorrection(attemptId);

            assertThat(fact).isEmpty();
            verify(client).findCorrection(attemptId, ORGANIZATION_ID);
        }

        @Test
        @DisplayName("Propagates exception when remote client throws during correction lookup")
        void propagatesExceptionOnCorrectionLookupFailure() {
            UUID attemptId = TheoreticalTestFixtures.DEFAULT_ATTEMPT_ID;

            when(client.findCorrection(attemptId, ORGANIZATION_ID)).thenThrow(new RuntimeException("Gateway 504 Timeout"));

            assertThatThrownBy(() -> reader.findCorrection(attemptId))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessageContaining("Gateway 504 Timeout");
        }
    }
}
