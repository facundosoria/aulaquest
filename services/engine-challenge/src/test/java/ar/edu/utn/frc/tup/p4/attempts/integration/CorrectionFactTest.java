package ar.edu.utn.frc.tup.p4.attempts.integration;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionResponse;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

/** Verifies the correction reference carried by correction facts and Tema 05 responses (#316). */
class CorrectionFactTest {

    private static final BigDecimal SCORE = new BigDecimal("70.00");

    @Test
    void aFactKeepsItsReference() {
        assertThat(new CorrectionFact("COMPLETED", SCORE, "corr-1").correctionId()).isEqualTo("corr-1");
    }

    @Test
    void aFactTrimsItsReference() {
        assertThat(new CorrectionFact("COMPLETED", SCORE, "  corr-1 ").correctionId()).isEqualTo("corr-1");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "\t"})
    void aMissingOrBlankReferenceIsNull(String reference) {
        assertThat(new CorrectionFact("COMPLETED", SCORE, reference).correctionId()).isNull();
    }

    @Test
    void theTwoArgumentFactHasNoReference() {
        CorrectionFact fact = new CorrectionFact("COMPLETED", SCORE);

        assertThat(fact.correctionId()).isNull();
        assertThat(fact).isEqualTo(new CorrectionFact("COMPLETED", SCORE, null));
    }

    @Test
    void factsWithDifferentReferencesAreDifferent() {
        assertThat(new CorrectionFact("COMPLETED", SCORE, "corr-1"))
                .isNotEqualTo(new CorrectionFact("COMPLETED", SCORE, "corr-2"));
    }

    @Test
    void tema05CorrectionReadsTheSnakeCaseReference() {
        UUID attemptId = UUID.randomUUID();
        PracticalCorrectionResponse response = new ObjectMapper().readValue("{\"attempt_id\":\"" + attemptId
                + "\",\"status\":\"COMPLETED\",\"quality\":82.5,\"correction_id\":\"corr-9\"}",
                PracticalCorrectionResponse.class);

        assertThat(response.correctionId()).isEqualTo("corr-9");
        assertThat(response.attemptId()).isEqualTo(attemptId);
    }

    @Test
    void anOlderTema05CorrectionWithoutReferenceStillReads() {
        PracticalCorrectionResponse response = new ObjectMapper().readValue(
                "{\"attempt_id\":\"" + UUID.randomUUID() + "\",\"status\":\"COMPLETED\",\"quality\":82.5}",
                PracticalCorrectionResponse.class);

        assertThat(response.correctionId()).isNull();
        assertThat(response.quality()).isEqualByComparingTo("82.5");
    }

    @Test
    void theThreeArgumentResponseHasNoReference() {
        assertThat(new PracticalCorrectionResponse(UUID.randomUUID(), "COMPLETED", SCORE).correctionId()).isNull();
    }
}
