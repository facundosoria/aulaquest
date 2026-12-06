package ar.edu.utn.frc.tup.p4.dtos.corrections;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - HU36-CA2: el constructor de conveniencia asienta la nota sin motivo.
 */
class SettleCorrectionRequestTest {

    @Test
    @DisplayName("HU107-CA1 · HU36-CA2 · el constructor de un solo argumento conserva la nota y deja el motivo en null")
    void scoreOnlyConstructorHasNoReason() {
        final SettleCorrectionRequest request = new SettleCorrectionRequest(new BigDecimal("17.50"));

        assertThat(request.points()).isEqualByComparingTo("17.50");
        assertThat(request.reason()).isNull();
    }
}
