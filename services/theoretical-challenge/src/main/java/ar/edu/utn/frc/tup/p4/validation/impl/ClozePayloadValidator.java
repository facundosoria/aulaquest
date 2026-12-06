package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Valida respuestas anidadas / Cloze (HU40): un texto con varios huecos, cada uno de
 * un subtipo (respuesta corta, palabra perdida, opcion multiple, etc.) con su propio
 * {@code payload} y {@code criterion}.
 *
 * <p>Cada hueco se valida delegando en el {@link PayloadValidator} de su subtipo, asi
 * Cloze no reimplementa la validacion de ningun tipo. Ademas exige que {@code payload.text}
 * no este vacio, que el peso de cada hueco sea positivo y que los pesos sumen el total
 * declarado (CA3). Un hueco no puede ser CLOZE: no se anida Cloze dentro de Cloze. Tampoco
 * puede ser una respuesta abierta (HU13): el Cloze se corrige solo y entero, y un hueco que
 * espera a un profesor no tiene con que puntuarse.</p>
 *
 * <p>Recibe los validadores de subtipo por {@link ObjectProvider} y no directamente:
 * como esta clase es a su vez un {@link PayloadValidator}, la inyeccion directa de la
 * lista se referenciaria a si misma y Spring detectaria un ciclo.</p>
 */
@Component
@RequiredArgsConstructor
public class ClozePayloadValidator implements PayloadValidator {

    /** Prefijo de los campos del hueco que vienen del payload, para reubicar las violaciones. */
    private static final String PAYLOAD_DOT = "payload.";

    /** Prefijo de los campos del hueco que vienen del criterion, para reubicar las violaciones. */
    private static final String CRITERION_DOT = "criterion.";

    /** El campo que senalan las violaciones de los pesos del criterion de esta clase. */
    private static final String CRITERION_BLANKS_FIELD = "criterion.blanks";

    /**
     * Desvio admitido entre la suma de los pesos de los huecos y {@code total_points}: tres 33,33 suman
     * 99,99 contra 100 y se aceptan; 0,06 de diferencia ya se rechaza.
     */
    private static final BigDecimal POINTS_SUM_TOLERANCE = new BigDecimal("0.05");

    /** Provee los validadores de subtipo, resuelto en forma diferida para romper el ciclo. */
    private final ObjectProvider<List<PayloadValidator>> validatorsProvider;

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#CLOZE}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.CLOZE;
    }

    /**
     * Valida el texto, los huecos del Cloze y la consistencia de sus pesos.
     *
     * @param payload   debe traer {@code text} no vacio y {@code blanks}, un array de huecos
     *                  con su {@code payload}
     * @param criterion debe traer {@code total_points} y {@code blanks} con {@code type},
     *                  {@code points} y {@code criterion} por hueco
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final JsonNode criterionBlanks = criterion.path("blanks");
        final JsonNode payloadBlanks = payload.path("blanks");
        final List<PayloadViolation> violations = new ArrayList<>();

        final JsonNode text = payload.path("text");
        if (!text.isString() || text.asText().isBlank()) {
            violations.add(new PayloadViolation("payload.text", "item.payload.cloze.text_required"));
        }

        if (!criterionBlanks.isArray() || criterionBlanks.isEmpty()) {
            violations.add(new PayloadViolation(CRITERION_BLANKS_FIELD, "item.criterion.cloze.blanks_required"));
            return violations;
        }
        if (!payloadBlanks.isArray() || payloadBlanks.size() != criterionBlanks.size()
                || StringUtils.countOccurrencesOf(text.asText(""), MissingWordPayloadValidator.GAP_MARKER) != payloadBlanks.size()) {
            violations.add(new PayloadViolation("payload.blanks", "item.payload.cloze.blanks_mismatch"));
            return violations;
        }

        final Map<ItemType, PayloadValidator> subValidators = subValidators();
        for (int i = 0; i < criterionBlanks.size(); i++) {
            violations.addAll(validateBlank(i, payloadBlanks.get(i), criterionBlanks.get(i), subValidators));
        }
        violations.addAll(validatePointsSum(criterion, criterionBlanks));
        return violations;
    }

    private List<PayloadViolation> validateBlank(final int index, final JsonNode payloadBlank,
                                                 final JsonNode criterionBlank,
                                                 final Map<ItemType, PayloadValidator> subValidators) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final ItemType subType = parseType(criterionBlank.path("type").asText(""));
        if (subType == null || subType == ItemType.CLOZE || !subValidators.containsKey(subType)) {
            violations.add(new PayloadViolation(
                    "criterion.blanks[" + index + "].type", "item.criterion.cloze.unsupported_subtype"));
            return violations;
        }
        final List<PayloadViolation> subViolations = subValidators.get(subType)
                .validate(payloadBlank.path("payload"), criterionBlank.path("criterion"));
        for (final PayloadViolation violation : subViolations) {
            violations.add(new PayloadViolation(blankField(index, violation.field()), violation.messageKey()));
        }
        return violations;
    }

    // Reubica el campo de una violacion delegada dentro del request de Cloze: mueve el
    // payload./criterion. del subtipo al frente y mete el indice del hueco en el medio, para
    // que el front asocie el error al hueco. Ej.: payload.options del hueco 0 -> payload.blanks[0].options.
    private String blankField(final int index, final String field) {
        final String marker = "blanks[" + index + "].";
        if (field.startsWith(PAYLOAD_DOT)) {
            return PAYLOAD_DOT + marker + field.substring(PAYLOAD_DOT.length());
        }
        if (field.startsWith(CRITERION_DOT)) {
            return CRITERION_DOT + marker + field.substring(CRITERION_DOT.length());
        }
        return PAYLOAD_DOT + marker + field;
    }

    private List<PayloadViolation> validatePointsSum(final JsonNode criterion, final JsonNode criterionBlanks) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final JsonNode totalNode = criterion.path("total_points");
        if (!JsonNumbers.isFinite(totalNode)) {
            violations.add(new PayloadViolation("criterion.total_points", "item.criterion.cloze.total_points_required"));
            return violations;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (final JsonNode blank : criterionBlanks) {
            final JsonNode points = blank.path("points");
            if (!JsonNumbers.isFinite(points)) {
                violations.add(new PayloadViolation(CRITERION_BLANKS_FIELD, "item.criterion.cloze.points_required"));
                return violations;
            }
            if (points.decimalValue().signum() <= 0) {
                violations.add(new PayloadViolation(CRITERION_BLANKS_FIELD, "item.criterion.cloze.points_must_be_positive"));
                return violations;
            }
            sum = sum.add(points.decimalValue());
        }
        if (sum.subtract(totalNode.decimalValue()).abs().compareTo(POINTS_SUM_TOLERANCE) > 0) {
            violations.add(new PayloadViolation(CRITERION_BLANKS_FIELD, "item.criterion.cloze.points_sum_mismatch"));
        }
        return violations;
    }

    private ItemType parseType(final String raw) {
        return Arrays.stream(ItemType.values())
                .filter(type -> type.name().equals(raw))
                .findFirst()
                .orElse(null);
    }

    private Map<ItemType, PayloadValidator> subValidators() {
        return validatorsProvider.getObject().stream()
                .filter(validator -> validator.supportedType() != ItemType.CLOZE
                        && !validator.supportedType().isCalculated()
                        && !validator.supportedType().needsTeacherReview())
                .collect(Collectors.toMap(PayloadValidator::supportedType, Function.identity()));
    }
}
