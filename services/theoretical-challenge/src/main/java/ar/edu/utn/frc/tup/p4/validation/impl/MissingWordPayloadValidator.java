package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Valida palabra perdida (HU37): {@code payload.text} trae el enunciado con
 * un marcador {@value #GAP_MARKER} por cada hueco, y {@code payload.gaps} las
 * opciones de cada uno (misma mecanica de opcion multiple de HU12, un hueco
 * por elemento). {@code criterion.gaps} indica el {@code correct_index} de
 * cada hueco, en el mismo orden.
 * El campo opcional {@code payload.interaction = "drag"} (HU39) solo indica
 * la presentacion en el front: solo admite "drag" o ausencia, sin alterar la correccion.
 *
 * <p>La cantidad de marcadores en el texto, la cantidad de huecos del payload
 * y la cantidad de huecos del criterion tienen que coincidir las tres: un
 * profesor que borra un hueco del texto pero no de las opciones, o al reves,
 * se entera en el alta y no cuando el alumno ya rindio.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class MissingWordPayloadValidator implements PayloadValidator {

    /** Marcador de hueco dentro de {@code payload.text}. */
    static final String GAP_MARKER = "___";

    /** Cantidad minima de opciones para que un hueco tenga sentido. */
    private static final int MIN_OPTIONS = 2;

    /** Campo de opciones por hueco. */
    private static final String PAYLOAD_GAPS_FIELD = "payload.gaps";

    /** El campo que senalan las violaciones del criterion de esta clase. */
    private static final String CRITERION_GAPS_FIELD = "criterion.gaps";

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#MISSING_WORD}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.MISSING_WORD;
    }

    /**
     * Valida el texto con marcadores, las opciones de cada hueco del payload
     * y el indice correcto de cada hueco del criterion.
     *
     * @param payload  debe traer {@code text} (con un {@value #GAP_MARKER} por hueco) y
     *                 {@code gaps}, un array de {@code {options: [...]}} con al menos {@value #MIN_OPTIONS}
     *                 opciones cada uno
     * @param criterion debe traer {@code gaps}, un array de {@code {correct_index}} en el mismo orden
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();

        final JsonNode interaction = payload.path("interaction");
        if (!interaction.isMissingNode() && (!interaction.isString() || !"drag".equals(interaction.asText()))) {
            violations.add(new PayloadViolation("payload.interaction", "item.payload.missing_word.interaction_invalid"));
        }

        final JsonNode textNode = payload.path("text");
        final boolean textValid = textNode.isString() && !textNode.asText().isBlank();
        if (!textValid) {
            violations.add(new PayloadViolation("payload.text", "item.payload.missing_word.text_required"));
        }

        final JsonNode gaps = payload.path("gaps");
        if (!gaps.isArray() || gaps.isEmpty()) {
            violations.add(new PayloadViolation(PAYLOAD_GAPS_FIELD, "item.payload.missing_word.gaps_min_size"));
            return violations;
        }

        if (textValid && markerCount(textNode.asText()) != gaps.size()) {
            violations.add(new PayloadViolation(PAYLOAD_GAPS_FIELD, "item.payload.missing_word.gaps_marker_mismatch"));
        }
        violations.addAll(optionsViolations(gaps));

        final JsonNode criterionGaps = criterion.path("gaps");
        if (!criterionGaps.isArray() || criterionGaps.size() != gaps.size()) {
            violations.add(new PayloadViolation(CRITERION_GAPS_FIELD, "item.criterion.missing_word.gaps_count_mismatch"));
            return violations;
        }
        violations.addAll(correctIndexViolations(gaps, criterionGaps));
        return violations;
    }

    /**
     * Cuenta cuantas veces aparece el marcador de hueco en el texto.
     *
     * @param text el enunciado con marcadores
     * @return la cantidad de ocurrencias, sin solaparse
     */
    private int markerCount(final String text) {
        int count = 0;
        int index = text.indexOf(GAP_MARKER);
        while (index != -1) {
            count++;
            index = text.indexOf(GAP_MARKER, index + GAP_MARKER.length());
        }
        return count;
    }

    /**
     * Si algun hueco del payload no trae al menos {@value #MIN_OPTIONS} opciones de texto.
     *
     * @param gaps los huecos declarados en el payload
     * @return a lo sumo una violacion agrupando todos los huecos con problemas
     */
    private List<PayloadViolation> optionsViolations(final JsonNode gaps) {
        boolean hasInvalidOptions = false;
        boolean hasDuplicateOptions = false;
        for (final JsonNode gap : gaps) {
            final JsonNode options = gap.path("options");
            final boolean valid = options.isArray() && options.size() >= MIN_OPTIONS && JsonArrays.isTextArray(options);
            hasInvalidOptions = hasInvalidOptions || !valid;
            final List<String> values = JsonArrays.textValuesOf(options);
            hasDuplicateOptions = hasDuplicateOptions || valid && values.stream().distinct().count() != values.size();
        }

        final List<PayloadViolation> violations = new ArrayList<>();
        if (hasInvalidOptions) {
            violations.add(new PayloadViolation(PAYLOAD_GAPS_FIELD, "item.payload.missing_word.options_min_size"));
        }
        if (hasDuplicateOptions) {
            violations.add(new PayloadViolation(PAYLOAD_GAPS_FIELD, "item.payload.missing_word.options_duplicated"));
        }
        return violations;
    }

    /**
     * Si algun hueco del criterion trae un {@code correct_index} fuera de rango
     * de las opciones de su propio hueco en el payload.
     *
     * @param gaps         los huecos del payload, ya validados en cantidad y opciones
     * @param criterionGaps los huecos del criterion, con la misma cantidad que {@code gaps}
     * @return a lo sumo una violacion agrupando todos los huecos con problemas
     */
    private List<PayloadViolation> correctIndexViolations(final JsonNode gaps, final JsonNode criterionGaps) {
        boolean hasInvalidIndex = false;
        for (int i = 0; i < criterionGaps.size(); i++) {
            final JsonNode correctIndex = criterionGaps.get(i).path("correct_index");
            final JsonNode options = gaps.get(i).path("options");
            final boolean valid = correctIndex.canConvertToInt() && options.isArray()
                    && correctIndex.asInt() >= 0 && correctIndex.asInt() < options.size();
            hasInvalidIndex = hasInvalidIndex || !valid;
        }

        final List<PayloadViolation> violations = new ArrayList<>();
        if (hasInvalidIndex) {
            violations.add(new PayloadViolation(CRITERION_GAPS_FIELD, "item.criterion.missing_word.correct_index_out_of_range"));
        }
        return violations;
    }
}
