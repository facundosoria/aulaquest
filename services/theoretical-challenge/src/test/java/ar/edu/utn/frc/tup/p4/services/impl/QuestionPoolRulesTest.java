package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Bolsa de preguntas: las reglas de sorteo de un pedido de composicion y lo que recibe cada intento.
 */
class QuestionPoolRulesTest {

    private static final BigDecimal FORTY = new BigDecimal("40.00");
    private static final BigDecimal THIRTY = new BigDecimal("30.00");

    /** Una fija de 40 y una bolsa de 3 preguntas de 30 de la que salen 2: cada intento recibe 100. */
    private static List<ContentItemRequest> fixedAndPool() {
        return List.of(new ContentItemRequest(1L, 1, FORTY),
                new ContentItemRequest(2L, 2, THIRTY, 1),
                new ContentItemRequest(3L, 3, THIRTY, 1),
                new ContentItemRequest(4L, 4, THIRTY, 1));
    }

    private static ComposeContentRequest request(final List<ContentItemRequest> items, final List<DrawRuleRequest> rules) {
        return new ComposeContentRequest(UUID.randomUUID(), items, null, null, null, null, null, null, null, rules, null);
    }

    private static void assertRejected(final Runnable call, final String message) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_DRAW_RULE_INVALID);
                    assertThat(ex.getReason()).isEqualTo(message);
                });
    }

    @Test
    @DisplayName("Sin reglas cada intento recibe todas las preguntas, como antes")
    void withoutRules_everyQuestionIsReceived() {
        final List<ContentItemRequest> items = List.of(new ContentItemRequest(1L, 1, FORTY),
                new ContentItemRequest(2L, 2, new BigDecimal("60.00")));

        assertThat(QuestionPoolRules.receivedPoints(request(items, null), QuizMode.STANDARD))
                .containsExactly(FORTY, new BigDecimal("60.00"));
    }

    @Test
    @DisplayName("Con una regla se suman las fijas y draw_count veces el puntaje de la bolsa")
    void withARule_theFixedAndTheDrawnPointsAreReceived() {
        assertThat(QuestionPoolRules.receivedPoints(request(fixedAndPool(), List.of(new DrawRuleRequest(1, 2))),
                QuizMode.STANDARD))
                .containsExactly(FORTY, THIRTY, THIRTY);
    }

    @Test
    @DisplayName("Una pregunta no puede nombrar una regla si el pedido no trae reglas")
    void aRuleNamedWithoutRules_isRejected() {
        assertRejected(() -> QuestionPoolRules.receivedPoints(request(fixedAndPool(), List.of()), QuizMode.STANDARD),
                QuestionPoolRules.UNKNOWN);
    }

    @Test
    @DisplayName("Una pregunta no puede nombrar una regla que no esta en draw_rules")
    void anUnknownRule_isRejected() {
        assertRejected(() -> QuestionPoolRules.receivedPoints(request(fixedAndPool(), List.of(new DrawRuleRequest(2, 1))),
                QuizMode.STANDARD), QuestionPoolRules.UNKNOWN);
    }

    @Test
    @DisplayName("El mago no admite reglas de sorteo")
    void theWizard_isRejected() {
        assertRejected(() -> QuestionPoolRules.receivedPoints(request(fixedAndPool(), List.of(new DrawRuleRequest(1, 2))),
                QuizMode.WIZARD), QuestionPoolRules.WIZARD_NOT_ALLOWED);
    }

    @Test
    @DisplayName("Dos reglas no pueden tener el mismo numero")
    void aDuplicatedRule_isRejected() {
        assertRejected(() -> QuestionPoolRules.receivedPoints(request(fixedAndPool(),
                List.of(new DrawRuleRequest(1, 2), new DrawRuleRequest(1, 1))), QuizMode.STANDARD),
                QuestionPoolRules.DUPLICATED);
    }

    @Test
    @DisplayName("Una regla no puede sortear mas preguntas de las que tiene")
    void drawingMoreThanThePool_isRejected() {
        assertRejected(() -> QuestionPoolRules.receivedPoints(request(fixedAndPool(), List.of(new DrawRuleRequest(1, 4))),
                QuizMode.STANDARD), QuestionPoolRules.NOT_ENOUGH_QUESTIONS);
    }

    @Test
    @DisplayName("Reparto equitativo: una regla de 1 pregunta sortea todas y se rechaza")
    void aRuleWithASingleQuestion_isRejected() {
        final List<ContentItemRequest> items = List.of(new ContentItemRequest(1L, 1, FORTY),
                new ContentItemRequest(2L, 2, new BigDecimal("60.00"), 1));

        assertRejected(() -> QuestionPoolRules.receivedPoints(request(items, List.of(new DrawRuleRequest(1, 1))),
                QuizMode.STANDARD), QuestionPoolRules.TOO_FEW_QUESTIONS);
    }

    @Test
    @DisplayName("Reparto equitativo: una regla que sortea todas sus preguntas (3 de 3) no reparte nada y se rechaza")
    void aRuleDrawingAllItsQuestions_isRejected() {
        assertRejected(() -> QuestionPoolRules.receivedPoints(request(fixedAndPool(), List.of(new DrawRuleRequest(1, 3))),
                QuizMode.STANDARD), QuestionPoolRules.TOO_FEW_QUESTIONS);
    }

    @Test
    @DisplayName("Reparto equitativo: con 2 preguntas la regla ya vale")
    void aRuleWithTwoQuestions_isAccepted() {
        final List<ContentItemRequest> items = List.of(new ContentItemRequest(1L, 1, FORTY),
                new ContentItemRequest(2L, 2, new BigDecimal("60.00"), 1),
                new ContentItemRequest(3L, 3, new BigDecimal("60.00"), 1));

        assertThat(QuestionPoolRules.receivedPoints(request(items, List.of(new DrawRuleRequest(1, 1))),
                QuizMode.STANDARD)).containsExactly(FORTY, new BigDecimal("60.00"));
    }

    @Test
    @DisplayName("Las preguntas de una regla tienen que valer lo mismo, asi todos los intentos valen igual")
    void unevenPointsInARule_areRejected() {
        final List<ContentItemRequest> items = List.of(new ContentItemRequest(1L, 1, FORTY),
                new ContentItemRequest(2L, 2, THIRTY, 1),
                new ContentItemRequest(3L, 3, FORTY, 1));

        assertRejected(() -> QuestionPoolRules.receivedPoints(request(items, List.of(new DrawRuleRequest(1, 1))),
                QuizMode.STANDARD), QuestionPoolRules.POINTS_MISMATCH);
    }

}
