package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** D-J: el motivo opcional de un cambio de nota. */
class CorrectionReasonsTest {

    @Test
    @DisplayName("D-J: sin motivo o en blanco se usa el texto estandar, siempre el mismo")
    void missingOrBlankReasonUsesTheStandardText() {
        assertThat(CorrectionReasons.orDefault(null)).isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);
        assertThat(CorrectionReasons.orDefault("")).isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);
        assertThat(CorrectionReasons.orDefault("   \t")).isEqualTo(CorrectionReasons.DEFAULT_MANUAL_REASON);
        assertThat(CorrectionReasons.DEFAULT_MANUAL_REASON).isNotBlank();
    }

    @Test
    @DisplayName("D-J: un motivo en blanco se convierte en null para el historial")
    void blankReasonBecomesNullForHistory() {
        assertThat(CorrectionReasons.blankToNull("   ")).isNull();
        assertThat(CorrectionReasons.blankToNull(null)).isNull();
    }

    @Test
    @DisplayName("D-J: un motivo escrito por el profesor se conserva, sin los espacios de los bordes")
    void aWrittenReasonIsKept() {
        assertThat(CorrectionReasons.orDefault("  Se contemplo el punto 3 ")).isEqualTo("Se contemplo el punto 3");
        assertThat(CorrectionReasons.orDefault("ok")).isEqualTo("ok");
    }
}
