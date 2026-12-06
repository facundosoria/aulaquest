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
 * Valida ordenar (HU12): {@code criterion.order} tiene que usar exactamente los
 * elementos de {@code payload.items}, sin faltantes ni repetidos.
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class OrderingPayloadValidator implements PayloadValidator {

    /** Cantidad minima de elementos para que ordenarlos tenga sentido. */
    private static final int MIN_ITEMS = 2;

    /** El campo que senalan todas las violaciones del criterion de esta clase. */
    private static final String CRITERION_ORDER_FIELD = "criterion.order";

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#ORDERING}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.ORDERING;
    }

    /**
     * Valida la lista de elementos del payload y que el orden del criterion sea
     * una permutacion exacta de esos elementos.
     *
     * @param payload  debe traer {@code items}, un array con al menos {@value MIN_ITEMS} elementos
     * @param criterion debe traer {@code order}, una permutacion de {@code payload.items}
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final JsonNode itemsNode = payload.path("items");
        final List<String> items = JsonArrays.textValuesOf(itemsNode);
        final List<PayloadViolation> violations = new ArrayList<>();
        if (items.size() < MIN_ITEMS) {
            violations.add(new PayloadViolation("payload.items", "item.payload.ordering.items_min_size"));
        } else if (!JsonArrays.isTextArray(itemsNode)) {
            violations.add(new PayloadViolation("payload.items", "item.payload.ordering.items_must_be_text"));
        } else if (items.stream().distinct().count() != items.size()) {
            violations.add(new PayloadViolation("payload.items", "item.payload.ordering.items_duplicated"));
        }

        final JsonNode orderNode = criterion.path("order");
        if (!orderNode.isArray()) {
            violations.add(new PayloadViolation(CRITERION_ORDER_FIELD, "item.criterion.ordering.order_required"));
            return violations;
        }

        if (!JsonArrays.isTextArray(orderNode)) {
            violations.add(new PayloadViolation(CRITERION_ORDER_FIELD, "item.criterion.ordering.order_must_be_text"));
        }
        violations.addAll(permutationViolations(items, JsonArrays.textValuesOf(orderNode)));
        return violations;
    }

    /**
     * Compara el orden propuesto contra los elementos del payload.
     *
     * @param items los elementos declarados en el payload
     * @param order la secuencia propuesta como clave
     * @return a lo sumo una violacion por cada forma de no ser una permutacion exacta
     */
    private List<PayloadViolation> permutationViolations(final List<String> items, final List<String> order) {
        final Set<String> seen = new HashSet<>();
        boolean hasUnknown = false;
        boolean hasDuplicate = false;
        for (final String value : order) {
            if (!items.contains(value)) {
                hasUnknown = true;
            } else if (!seen.add(value)) {
                hasDuplicate = true;
            }
        }

        final List<PayloadViolation> violations = new ArrayList<>();
        if (hasUnknown) {
            violations.add(new PayloadViolation(CRITERION_ORDER_FIELD, "item.criterion.ordering.unknown_element"));
        }
        if (hasDuplicate) {
            violations.add(new PayloadViolation(CRITERION_ORDER_FIELD, "item.criterion.ordering.duplicate_element"));
        }
        if (!seen.containsAll(items)) {
            violations.add(new PayloadViolation(CRITERION_ORDER_FIELD, "item.criterion.ordering.missing_element"));
        }
        return violations;
    }
}
