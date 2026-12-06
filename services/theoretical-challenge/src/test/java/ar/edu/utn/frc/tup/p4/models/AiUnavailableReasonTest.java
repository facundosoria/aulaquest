package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.services.LlmCorrectionPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Avisos de IA - Como se traduce cada falla del Tema 07 al motivo que ve el profesor. */
class AiUnavailableReasonTest {

    /**
     * @param policy el {@code unavailable_reason} del Tema 07 (4.70.0)
     * @param reason el motivo que ve el profesor
     */
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"KEY_NO_BALANCE,TEACHER_KEY_NO_BALANCE", "KEY_SUSPENDED,TEACHER_KEY_SUSPENDED",
            "FUNCTION_REQUIRES_TEACHER_KEY,TEACHER_KEY_REQUIRED", "FUNCTION_OFF,FUNCTION_OFF", "STUDENT_CAP,USAGE_CAP",
            "FALLBACK_CAP,USAGE_CAP", "DEPENDENCY_UNAVAILABLE,TECHNICAL", "UN_MOTIVO_NUEVO,TECHNICAL"})
    @DisplayName("Avisos de IA: cada corte de politica del Tema 07 tiene su motivo; uno desconocido es TECHNICAL")
    void eachPolicyReasonIsTranslated(final String policy, final AiUnavailableReason reason) {
        assertThat(AiUnavailableReason.ofPolicy(policy)).isEqualTo(reason);
    }

    @Test
    @DisplayName("Avisos de IA: sin unavailable_reason la IA fallo por otra causa: TECHNICAL")
    void withoutPolicyReasonItIsTechnical() {
        assertThat(AiUnavailableReason.ofPolicy(null)).isEqualTo(AiUnavailableReason.TECHNICAL);
    }

    /**
     * @param failure una falla del Tema 07 o nuestra que no es la respuesta en blanco ni el 404
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = LlmCorrectionPort.Failure.class, names = {"BLANK_ANSWER", "DISABLED", "AI_UNAVAILABLE"},
            mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Avisos de IA / D20: el resto de las fallas es TECHNICAL, sin el detalle tecnico")
    void otherFailuresAreTechnical(final LlmCorrectionPort.Failure failure) {
        assertThat(new LlmCorrectionPort.Unavailable(failure).reason()).isEqualTo(AiUnavailableReason.TECHNICAL);
    }

    @Test
    @DisplayName("Avisos de IA: la respuesta en blanco y el 404 tienen su propio motivo")
    void blankAndDisabledHaveTheirOwnReason() {
        assertThat(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.BLANK_ANSWER).reason())
                .isEqualTo(AiUnavailableReason.BLANK_ANSWER);
        assertThat(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.DISABLED).reason())
                .isEqualTo(AiUnavailableReason.AI_DISABLED);
    }

    @Test
    @DisplayName("Avisos de IA: AI_UNAVAILABLE usa el corte de politica que mando el Tema 07")
    void aiUnavailableUsesThePolicyReason() {
        assertThat(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.AI_UNAVAILABLE, "STUDENT_CAP").reason())
                .isEqualTo(AiUnavailableReason.USAGE_CAP);
        assertThat(new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.AI_UNAVAILABLE).reason())
                .isEqualTo(AiUnavailableReason.TECHNICAL);
    }
}
