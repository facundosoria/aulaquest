package ar.edu.utn.frc.tup.p4.reporting.services.risk;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Unit tests for {@link RiskEvaluationResult} factor formatting.
 */
@Tag("unit")
@DisplayName("Unit tests for RiskEvaluationResult")
class RiskEvaluationResultTest {

    @Test
    @DisplayName("getJoinedRiskFactors: the default empty factors yield null")
    void getJoinedRiskFactors_emptyFactors_returnsNull() {
        // GIVEN
        final RiskEvaluationResult result = new RiskEvaluationResult();

        // WHEN
        final String joined = result.getJoinedRiskFactors();

        // THEN
        assertNull(joined);
    }

    @Test
    @DisplayName("getJoinedRiskFactors: null factors yield null")
    void getJoinedRiskFactors_nullFactors_returnsNull() {
        // GIVEN
        final RiskEvaluationResult result = new RiskEvaluationResult();
        result.setRiskFactors(null);

        // WHEN
        final String joined = result.getJoinedRiskFactors();

        // THEN
        assertNull(joined);
    }

    @Test
    @DisplayName("getJoinedRiskFactors: several factors are joined with commas")
    void getJoinedRiskFactors_multipleFactors_joinsWithCommas() {
        // GIVEN
        final RiskEvaluationResult result = new RiskEvaluationResult();
        result.setRiskFactors(List.of("LOW_ATTEMPTS", "HIGH_FAILURES"));

        // WHEN
        final String joined = result.getJoinedRiskFactors();

        // THEN
        assertEquals("LOW_ATTEMPTS,HIGH_FAILURES", joined);
    }

    @Test
    @DisplayName("getJoinedRiskFactors: a single factor is returned without a comma")
    void getJoinedRiskFactors_singleFactor_returnsWithoutComma() {
        // GIVEN
        final RiskEvaluationResult result = new RiskEvaluationResult();
        result.setRiskFactors(List.of("INACTIVITY_GT_10_DAYS"));

        // WHEN
        final String joined = result.getJoinedRiskFactors();

        // THEN
        assertEquals("INACTIVITY_GT_10_DAYS", joined);
    }

    @Test
    @DisplayName("getJoinedRiskFactors: an explicitly empty factor list yields null")
    void getJoinedRiskFactors_explicitEmptyList_returnsNull() {
        // GIVEN
        final RiskEvaluationResult result = new RiskEvaluationResult();
        result.setRiskFactors(List.of());

        // WHEN
        final String joined = result.getJoinedRiskFactors();

        // THEN
        assertNull(joined);
    }
}
