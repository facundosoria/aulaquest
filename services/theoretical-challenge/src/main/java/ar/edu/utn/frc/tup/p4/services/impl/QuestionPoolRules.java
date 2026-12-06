package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.QuizMode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Bolsa de preguntas: las reglas de sorteo de un pedido de composicion.
 *
 * <p>Una regla sortea {@code draw_count} preguntas distintas de las que la nombran. Las preguntas de una
 * regla valen lo mismo, asi que todos los intentos valen lo mismo: lo que recibe uno son las fijas y
 * {@code draw_count} veces el puntaje de cada regla, y eso es lo que tiene que sumar 100,00 con la
 * tolerancia de D-G ({@link FullScoreRule}).</p>
 *
 * <p>Los rechazos son 422 con el campo y la clave i18n, la misma convencion que el resto de la
 * composicion.</p>
 */
final class QuestionPoolRules {

    /** Un cuestionario del mago se juega por sus propias rutas, que no conocen el sorteo. */
    static final String WIZARD_NOT_ALLOWED = "draw_rules: content.draw_rule.wizard_not_allowed";

    /** Dos reglas con el mismo numero. */
    static final String DUPLICATED = "draw_rules: content.draw_rule.duplicated";

    /** Una pregunta nombra una regla que no esta en {@code draw_rules}. */
    static final String UNKNOWN = "items: content.draw_rule.unknown";

    /** Una regla sortea mas preguntas de las que tiene. */
    static final String NOT_ENOUGH_QUESTIONS = "draw_rules: content.draw_rule.not_enough_questions";

    /** Una regla que sortea todas sus preguntas (1 de 1, 2 de 2): siempre da las mismas, no reparte nada. */
    static final String TOO_FEW_QUESTIONS = "draw_rules: content.draw_rule.too_few_questions";

    /** Las preguntas de una regla no valen lo mismo. */
    static final String POINTS_MISMATCH = "items: content.draw_rule.points_mismatch";

    private QuestionPoolRules() {
    }

    /**
     * Valida las reglas y devuelve los puntajes que recibe cada intento, para la regla de los 100,00.
     *
     * @param request  el pedido de composicion
     * @param quizMode el modo ya resuelto del contenido
     * @return el puntaje de cada fija y, por regla, {@code draw_count} veces el de sus preguntas; sin reglas,
     *         el de todas las preguntas
     * @throws TheoryException 422 si las reglas no se pueden cumplir
     */
    static List<BigDecimal> receivedPoints(final ComposeContentRequest request, final QuizMode quizMode) {
        final List<DrawRuleRequest> rules = request.drawRulesOrEmpty();
        final List<ContentItemRequest> items = request.items();
        if (rules.isEmpty()) {
            requireNoRuleNamed(items);
            return items.stream().map(ContentItemRequest::points).toList();
        }
        if (quizMode == QuizMode.WIZARD) {
            throw invalid(WIZARD_NOT_ALLOWED);
        }
        final Set<Integer> numbers = new HashSet<>();
        for (final DrawRuleRequest rule : rules) {
            if (!numbers.add(rule.rule())) {
                throw invalid(DUPLICATED);
            }
        }
        if (items.stream().map(ContentItemRequest::drawRule).filter(Objects::nonNull).anyMatch(rule -> !numbers.contains(rule))) {
            throw invalid(UNKNOWN);
        }
        final Map<Integer, List<BigDecimal>> pointsByRule = items.stream()
                .filter(item -> item.drawRule() != null)
                .collect(Collectors.groupingBy(ContentItemRequest::drawRule,
                        Collectors.mapping(ContentItemRequest::points, Collectors.toList())));
        final List<BigDecimal> received = new ArrayList<>(items.stream()
                .filter(item -> item.drawRule() == null)
                .map(ContentItemRequest::points)
                .toList());
        for (final DrawRuleRequest rule : rules) {
            final List<BigDecimal> members = pointsByRule.getOrDefault(rule.rule(), List.of());
            if (members.size() < rule.drawCount()) {
                throw invalid(NOT_ENOUGH_QUESTIONS);
            }
            if (members.size() == rule.drawCount()) {
                throw invalid(TOO_FEW_QUESTIONS);
            }
            final BigDecimal each = members.getFirst();
            if (members.stream().anyMatch(points -> points.compareTo(each) != 0)) {
                throw invalid(POINTS_MISMATCH);
            }
            received.addAll(Collections.nCopies(rule.drawCount(), each));
        }
        return received;
    }

    /**
     * Sin reglas, ninguna pregunta puede nombrar una.
     *
     * @param items las preguntas del pedido
     */
    private static void requireNoRuleNamed(final List<ContentItemRequest> items) {
        if (items.stream().anyMatch(item -> item.drawRule() != null)) {
            throw invalid(UNKNOWN);
        }
    }

    private static TheoryException invalid(final String message) {
        return new TheoryException(TheoryErrorCode.THEORY_CONTENT_DRAW_RULE_INVALID, message);
    }
}
