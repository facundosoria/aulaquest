package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** HU38 (#3098): la simple se corrige igual que la calculada; lo simple es el alta. */
class CalculatedSimpleCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final CalculatedSimpleCorrector corrector =
            new CalculatedSimpleCorrector(new NumericCorrector(), new Exp4jFormulaEvaluator());

    @Test
    @DisplayName("supportedType es CALCULATED_SIMPLE")
    void supportedTypeIsCalculatedSimple() {
        assertThat(corrector.supportedType()).isEqualTo(ItemType.CALCULATED_SIMPLE);
    }

    @Test
    @DisplayName("HU38: 3x + 2 con x = 4.25 da 14.75; dentro del margen acierta y fuera no")
    void itScoresAgainstTheDrawWithTheTolerance() {
        final JsonNode criterion = MAPPER.readTree("""
                {"formula": "3 * x + 2", "tolerance": 0.01, "values": {"x": 4.25}}
                """);

        assertThat(corrector.score(criterion, MAPPER.readTree("{\"value\": 14.75}"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, MAPPER.readTree("{\"value\": 14.76}"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, MAPPER.readTree("{\"value\": 14.8}"))).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
