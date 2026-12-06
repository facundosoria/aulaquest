package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.OptionList;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * HU48 (FIX-5) - Valida los ids de opcion que manda el profesor ({@code option_ids},
 * {@code left_ids}, {@code right_ids}, {@code item_ids}; ver {@link OptionList}).
 *
 * <p>Los ids son opcionales: si no vienen, los completa el servicio. Si vienen, tienen que
 * nombrar sin ambiguedad a cada opcion: uno por opcion, texto no vacio, sin repetir. Un id
 * repetido haria imposible decidir si una edicion es una errata o un cambio de clave (CI-67).</p>
 *
 * <p>Corre despues del validador del tipo y solo mira los ids: si la lista misma esta mal,
 * ese problema ya lo informo el validador del tipo.</p>
 */
public final class OptionIdsValidator {

    /** Largo maximo de un id de opcion. */
    public static final int MAX_ID_LENGTH = 40;

    /** Prefijo de las claves i18n de esta validacion. */
    private static final String KEY = "item.payload.option_ids.";

    private OptionIdsValidator() {
    }

    /**
     * Los problemas de los ids de opcion de un payload.
     *
     * @param type    el tipo de la pregunta
     * @param payload el payload ya normalizado en snake_case
     * @return a lo sumo un problema por lista, vacio si los ids estan bien o no vinieron
     */
    public static List<PayloadViolation> validate(final ItemType type, final JsonNode payload) {
        final List<PayloadViolation> violations = new ArrayList<>();
        for (final OptionList list : OptionList.of(type)) {
            final JsonNode options = list.list(payload);
            final JsonNode ids = list.declaredIds(payload);
            if (!options.isArray() || ids.isMissingNode() || ids.isNull()) {
                continue;
            }
            final String problem = problemOf(ids, options.size());
            if (problem != null) {
                violations.add(new PayloadViolation("payload." + list.idsField(), KEY + problem));
            }
        }
        return violations;
    }

    private static String problemOf(final JsonNode ids, final int optionCount) {
        if (!ids.isArray() || !JsonArrays.isTextArray(ids) || !allStrings(ids)) {
            return "must_be_text";
        }
        if (ids.size() != optionCount) {
            return "size_mismatch";
        }
        final Set<String> seen = new HashSet<>();
        for (final JsonNode id : ids) {
            if (id.asString().isBlank()) {
                return "blank";
            }
            if (id.asString().length() > MAX_ID_LENGTH) {
                return "too_long";
            }
            if (!seen.add(id.asString())) {
                return "duplicated";
            }
        }
        return null;
    }

    private static boolean allStrings(final JsonNode ids) {
        for (final JsonNode id : ids) {
            if (!id.isString()) {
                return false;
            }
        }
        return true;
    }
}
