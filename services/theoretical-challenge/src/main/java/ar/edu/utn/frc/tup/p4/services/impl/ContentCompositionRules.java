package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.QuizMode;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Las reglas puras de la composicion de un cuestionario: que escala y que modo acepta el pedido (HU71, HU78) y si
 * una version nueva cambia las preguntas o solo la configuracion (historial). No tocan la base, asi que viven aparte
 * de {@link BankContentComposer}, que orquesta la composicion, para que no supere el limite de God Class de PMD.
 */
final class ContentCompositionRules {

    /** HU71 (D15): las unicas escalas que puede elegir un profesor, las mismas que ck_contents_grade_scale. */
    private static final Set<Integer> SUPPORTED_GRADE_SCALES = Set.of(10, 100);

    /** HU71 CA2: el campo y la clave i18n que traduce el front. */
    static final String INVALID_GRADE_SCALE = "grade_scale: content.grade_scale.invalid";

    /** HU78: el campo y la clave i18n de un modo que no es ninguno de {@link QuizMode}. */
    static final String INVALID_QUIZ_MODE = "quiz_mode: content.quiz_mode.invalid";

    /**
     * La escala de nota del contenido nuevo (HU71, D15): 10 o 100, y 100 cuando el
     * pedido no envia ninguna.
     *
     * <p>422 y no 400, con el campo y la clave i18n, la misma convencion que los tipos
     * de pregunta diferidos (HU13): el cuerpo esta bien formado, pero el valor no es
     * uno que el servicio acepte.</p>
     *
     * @param requested la escala enviada, o {@code null}
     * @return la escala a guardar
     */
    static int gradeScaleOf(final Integer requested) {
        if (requested == null) {
            return ContentEntity.DEFAULT_GRADE_SCALE;
        }
        if (!SUPPORTED_GRADE_SCALES.contains(requested)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_GRADE_SCALE_INVALID, INVALID_GRADE_SCALE);
        }
        return requested;
    }

    /**
     * El modo del contenido nuevo (HU78): {@code STANDARD} o {@code WIZARD}, y
     * {@code STANDARD} cuando el pedido no envia ninguno.
     *
     * <p>422 con el campo y la clave i18n, como la escala (HU71). Se compara el nombre
     * exacto: los valores del contrato viajan en mayusculas.</p>
     *
     * @param requested el modo enviado, o {@code null}
     * @return el modo a guardar
     */
    static QuizMode quizModeOf(final String requested) {
        if (requested == null) {
            return QuizMode.STANDARD;
        }
        return Arrays.stream(QuizMode.values())
                .filter(mode -> mode.name().equals(requested))
                .findFirst()
                .orElseThrow(() -> new TheoryException(TheoryErrorCode.THEORY_CONTENT_QUIZ_MODE_INVALID, INVALID_QUIZ_MODE));
    }

    /**
     * Si cambio la configuracion del cuestionario entre una version y la siguiente (historial de cuestionarios).
     *
     * @param before la version vigente
     * @param after  la version nueva
     * @return {@code true} si cambio la escala, el modo, la presentacion, la navegacion, el nivel o el orden al azar
     */
    static boolean configurationChanged(final ContentEntity before, final ContentEntity after) {
        return !before.getGradeScale().equals(after.getGradeScale()) || before.getQuizMode() != after.getQuizMode()
                || before.getPresentationMode() != after.getPresentationMode() || before.getNavigation() != after.getNavigation()
                || before.getLevelKind() != after.getLevelKind() || before.isShuffleQuestions() != after.isShuffleQuestions();
    }

    /**
     * Compara las preguntas y puntajes del pedido con la version vigente.
     * @param before version vigente
     * @param request nuevo cuestionario
     * @return si conserva las preguntas, su orden y su puntaje
     */
    static boolean sameQuestions(final ContentEntity before, final ComposeContentRequest request) {
        if (before.getItems().size() != request.items().size()) {
            return false;
        }
        for (int index = 0; index < request.items().size(); index++) {
            final var current = before.getItems().get(index);
            final var requested = request.items().get(index);
            if (!current.getItemVersion().getId().equals(requested.itemVersionId())
                    || !current.getOrder().equals(requested.order())
                    || current.getPoints().compareTo(requested.points()) != 0
                    || !Objects.equals(current.getDrawRule() == null ? null : current.getDrawRule().getRuleNumber(),
                            requested.drawRule())) {
                return false;
            }
        }
        // Bolsa de preguntas: cambiar cuantas sortea una regla, o como las reparte, cambia lo que recibe cada intento.
        return before.getDrawRules().stream().filter(rule -> !rule.isDeleted())
                .map(rule -> new DrawRuleRequest(rule.getRuleNumber(), rule.getDrawCount(), rule.getDistributionMode()))
                .collect(Collectors.toSet())
                .equals(request.drawRulesOrEmpty().stream()
                        .map(rule -> new DrawRuleRequest(rule.rule(), rule.drawCount(), rule.distributionModeOrDefault()))
                        .collect(Collectors.toSet()));
    }

    private ContentCompositionRules() {
    }
}
