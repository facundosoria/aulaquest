package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Valida emparejar (HU12): {@code payload.left} y {@code payload.right} traen
 * los elementos de cada lado, y cada par de {@code criterion.pairs} referencia
 * elementos que existen de verdad en esas listas.
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class MatchingPayloadValidator implements PayloadValidator {

    /** Cantidad minima de elementos por lado y de pares para que haya algo que emparejar. */
    private static final int MIN_ELEMENTS = 1;

    /** El campo que senalan todas las violaciones del criterion de esta clase. */
    private static final String PAIRS_FIELD = "criterion.pairs";

    /** Nombre de la propiedad del lado izquierdo. */
    private static final String LEFT_KEY = "left";

    /** Nombre de la propiedad del lado derecho. */
    private static final String RIGHT_KEY = "right";

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#MATCHING}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.MATCHING;
    }

    /**
     * Valida las listas del payload y que cada par del criterion referencie elementos existentes.
     *
     * @param payload  debe traer {@code left} y {@code right}, dos arrays no vacios
     * @param criterion debe traer {@code pairs}, un array de objetos {@code {left, right}}
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final JsonNode leftNode = payload.path(LEFT_KEY);
        final JsonNode rightNode = payload.path(RIGHT_KEY);
        final List<String> left = JsonArrays.textValuesOf(leftNode);
        final List<String> right = JsonArrays.textValuesOf(rightNode);

        final List<PayloadViolation> violations = new ArrayList<>();
        if (left.size() < MIN_ELEMENTS) {
            violations.add(new PayloadViolation("payload.left", "item.payload.matching.left_required"));
        }
        if (right.size() < MIN_ELEMENTS) {
            violations.add(new PayloadViolation("payload.right", "item.payload.matching.right_required"));
        }
        if (hasDuplicates(left)) {
            violations.add(new PayloadViolation("payload.left", "item.payload.matching.duplicate_left_elements"));
        }
        if (hasDuplicates(right)) {
            violations.add(new PayloadViolation("payload.right", "item.payload.matching.duplicate_right_elements"));
        }
        if ((leftNode.isArray() && !JsonArrays.isTextArray(leftNode))
                || (rightNode.isArray() && !JsonArrays.isTextArray(rightNode))) {
            violations.add(new PayloadViolation("payload", "item.payload.matching.elements_must_be_text"));
        }

        final JsonNode pairs = criterion.path("pairs");
        if (!pairs.isArray() || pairs.size() < MIN_ELEMENTS) {
            violations.add(new PayloadViolation(PAIRS_FIELD, "item.criterion.matching.pairs_required"));
            return violations;
        }
        violations.addAll(unknownElementViolations(pairs, left, right));
        violations.addAll(duplicateLeftViolations(pairs));
        violations.addAll(unpairedLeftViolations(pairs, left));
        return violations;
    }

    /**
     * Si el mismo elemento de {@code left} aparece en mas de un par, la clave es
     * ambigua: no queda claro con cual de los dos {@code right} se corrige.
     *
     * @param pairs los pares declarados en el criterion
     * @return una violacion si algun elemento izquierdo se empareja dos veces
     */
    private List<PayloadViolation> duplicateLeftViolations(final JsonNode pairs) {
        final Set<String> seen = new HashSet<>();
        boolean hasDuplicate = false;
        for (final JsonNode pair : pairs) {
            if (!seen.add(pair.path(LEFT_KEY).asText(""))) {
                hasDuplicate = true;
            }
        }

        final List<PayloadViolation> violations = new ArrayList<>();
        if (hasDuplicate) {
            violations.add(new PayloadViolation(PAIRS_FIELD, "item.criterion.matching.duplicate_left"));
        }
        return violations;
    }

    /**
     * Si algun par referencia un elemento inexistente de alguno de los dos lados.
     *
     * <p>Agrupa por categoria en vez de senalar el indice del par: alcanza para
     * que el profesor sepa que corregir, y evita depender de la forma en que
     * Bean Validation representa un indice de array en el {@code propertyPath}.</p>
     *
     * @param pairs los pares declarados en el criterion
     * @param left  los elementos validos del lado izquierdo
     * @param right los elementos validos del lado derecho
     * @return a lo sumo una violacion por lado con una referencia invalida
     */
    private List<PayloadViolation> unknownElementViolations(final JsonNode pairs, final List<String> left, final List<String> right) {
        boolean hasUnknownLeft = false;
        boolean hasUnknownRight = false;
        for (final JsonNode pair : pairs) {
            hasUnknownLeft = hasUnknownLeft || !left.contains(pair.path(LEFT_KEY).asText(""));
            hasUnknownRight = hasUnknownRight || !right.contains(pair.path(RIGHT_KEY).asText(""));
        }

        final List<PayloadViolation> violations = new ArrayList<>();
        if (hasUnknownLeft) {
            violations.add(new PayloadViolation(PAIRS_FIELD, "item.criterion.matching.unknown_left_element"));
        }
        if (hasUnknownRight) {
            violations.add(new PayloadViolation(PAIRS_FIELD, "item.criterion.matching.unknown_right_element"));
        }
        return violations;
    }

    /**
     * Si algun elemento de {@code payload.left} no tiene par asignado en
     * {@code criterion.pairs} (HU59, #3020).
     *
     * @param pairs los pares declarados en el criterion
     * @param left  los elementos validos del lado izquierdo
     * @return una violacion si algun elemento izquierdo queda sin par
     */
    private List<PayloadViolation> unpairedLeftViolations(final JsonNode pairs, final List<String> left) {
        final Set<String> pairedLefts = new HashSet<>();
        for (final JsonNode pair : pairs) {
            pairedLefts.add(pair.path(LEFT_KEY).asText(""));
        }
        boolean hasUnpaired = false;
        for (final String element : left) {
            if (!pairedLefts.contains(element)) {
                hasUnpaired = true;
                break;
            }
        }
        final List<PayloadViolation> violations = new ArrayList<>();
        if (hasUnpaired) {
            violations.add(new PayloadViolation(PAIRS_FIELD, "item.criterion.matching.unpaired_left_element"));
        }
        return violations;
    }

    /**
     * Revisa si una lista contiene elementos duplicados (HU59, #3020).
     *
     * @param elements lista de elementos
     * @return true si hay al menos un elemento repetido
     */
    private boolean hasDuplicates(final List<String> elements) {
        final Set<String> seen = new HashSet<>();
        for (final String element : elements) {
            if (!seen.add(element)) {
                return true;
            }
        }
        return false;
    }
}
