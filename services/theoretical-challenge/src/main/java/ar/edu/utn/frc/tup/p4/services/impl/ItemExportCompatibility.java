package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import tools.jackson.databind.JsonNode;
import java.util.Set;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.List;
import java.text.Normalizer;
import java.util.regex.Pattern;

/** HU114 - Rechaza conversiones que cambiarian la pregunta o su correccion; JSON conserva el original. */
final class ItemExportCompatibility {
    /** La consigna de una respuesta abierta. */
    private static final String INSTRUCTIONS = "instructions";
    /** La rubrica de texto de una respuesta abierta. */
    static final String RUBRIC = "rubric";

    /** El parametro del rechazo con el motivo para el docente. */
    static final String REASON = "reason";
    /** Reglas avanzadas de puntaje del banco. */
    private static final String SCORING = "scoring";

    /** Misma descomposicion NFD que ShortAnswerCorrector (HU41). */
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}");

    private ItemExportCompatibility() {
    }

    /**
     * Valida la representacion comun a los formatos simples.
     * @param question pregunta completa
     * @param format formato destino para el contrato de errores
     */
    static void requireSimple(final ItemExportQuestion question, final String format) {
        // BAN-04: ai_correction es configuracion, no contenido. JSON y la planilla (columna ai_correction) la
        // conservan; GIFT y Moodle XML no tienen donde escribirla y exportan la abierta sin ella.
        final boolean tabular = "csv".equals(format) || XlsxItemFileReader.EXTENSION.equals(format);
        if (!ItemFileTypes.of(format).contains(question.type())) {
            throw rejected(question, format, "tipo no admitido por este formato");
        }
        switch (question.type()) {
            case MULTIPLE_CHOICE -> requireMultipleChoice(question, format, tabular);
            case TRUE_FALSE -> {
                fields(question, format, question.payload(), Set.of());
                fields(question, format, question.criterion(), Set.of("correct_value", SCORING));
            }
            case SHORT_ANSWER -> {
                fields(question, format, question.payload(), Set.of());
                fields(question, format, question.criterion(), Set.of("answers", "fuzzy_tolerance", SCORING));
                if (question.criterion().path("fuzzy_tolerance").asBoolean(false)) {
                    throw rejected(question, format, "la tolerancia de escritura no tiene equivalencia en este formato");
                }
            }
            case NUMERIC -> {
                fields(question, format, question.payload(), Set.of());
                fields(question, format, question.criterion(), Set.of("expected_value", "tolerance", SCORING));
            }
            case OPEN_ANSWER -> {
                fields(question, format, question.payload(), Set.of(INSTRUCTIONS));
                // La rubrica de texto va en la columna rubric de la planilla y en el graderinfo de Moodle XML, que es
                // de donde la importa (HU109). GIFT no tiene donde guardarla.
                final boolean keepsRubric = (tabular || MoodleXmlItemFileReader.EXTENSION.equals(format))
                        && question.criterion().path(RUBRIC).isString();
                fields(question, format, question.criterion(), keepsRubric ? Set.of(RUBRIC) : Set.of());
            }
            case MATCHING, ORDERING -> requireList(question, format);
            default -> throw rejected(question, format, "tipo no admitido por este formato");
        }
        final JsonNode scoring = question.criterion().path(SCORING);
        fields(question, format, scoring, Set.of("mode", "floor"));
        if ((!scoring.path("mode").isMissingNode() && !"SINGLE".equals(scoring.path("mode").asText()))
                || scoring.path("floor").asInt(0) != 0) {
            throw rejected(question, format, "el modo de puntaje o la penalizacion no tienen equivalencia en este formato");
        }
    }

    private static void requireMultipleChoice(final ItemExportQuestion question, final String format, final boolean tabular) {
        fields(question, format, question.payload(), Set.of("options", "option_ids"));
        fields(question, format, question.criterion(), Set.of("correct_index", SCORING));
        if (!question.criterion().path("correct_index").canConvertToInt()) {
            throw rejected(question, format, "se requiere una unica respuesta correcta");
        }
        if (tabular && question.payload().path("options").size() > ItemRowMapper.MAX_OPTIONS) {
            throw rejected(question, format, "la planilla admite como maximo seis opciones");
        }
        for (final JsonNode option : question.payload().path("options")) {
            if (option.asText().isBlank()) {
                throw rejected(question, format, "una opcion vacia no se puede importar fielmente en este formato");
            }
        }
    }

    /**
     * Emparejar y ordenar. Los ids de opcion son identidades locales y no viajan en ningun formato simple, como en
     * opcion multiple.
     *
     * @param question la pregunta, de emparejar u ordenar
     * @param format   el formato destino
     */
    private static void requireList(final ItemExportQuestion question, final String format) {
        if (question.type() == ItemType.MATCHING) {
            fields(question, format, question.payload(), Set.of(MatchingAndOrdering.LEFT, MatchingAndOrdering.RIGHT,
                    "left_ids", "right_ids"));
            fields(question, format, question.criterion(), Set.of(MatchingAndOrdering.PAIRS, SCORING));
            requireText(question, format, question.payload().path(MatchingAndOrdering.LEFT));
            requireText(question, format, question.payload().path(MatchingAndOrdering.RIGHT));
        } else {
            fields(question, format, question.payload(), Set.of(MatchingAndOrdering.ITEMS, "item_ids"));
            fields(question, format, question.criterion(), Set.of(MatchingAndOrdering.ORDER, SCORING));
            requireText(question, format, question.criterion().path(MatchingAndOrdering.ORDER));
        }
    }

    /**
     * Un elemento vacio de emparejar u ordenar no se puede escribir: los formatos lo descartan al leer, y en Moodle un
     * elemento izquierdo vacio es un distractor.
     *
     * @param question la pregunta
     * @param format   el formato destino
     * @param elements los elementos de una lista
     */
    private static void requireText(final ItemExportQuestion question, final String format, final JsonNode elements) {
        for (final JsonNode element : elements) {
            if (element.asText("").isBlank()) {
                throw rejected(question, format, "un elemento vacio no se puede importar fielmente en este formato");
            }
        }
    }

    private static void fields(final ItemExportQuestion question, final String format,
                               final JsonNode node, final Set<String> allowed) {
        if (node.isObject() && !allowed.containsAll(node.propertyNames())) {
            throw rejected(question, format, "contiene campos que este formato no puede conservar");
        }
    }

    /**
     * El enunciado de una pregunta en Moodle XML o GIFT. Moodle no tiene consigna aparte en un ensayo: la consigna
     * propia va al final del enunciado, como hace Moodle, y la que el importador pone por defecto no se escribe.
     *
     * @param question la pregunta
     * @return el enunciado, con la consigna de una abierta si tiene una propia
     */
    static String moodleStatement(final ItemExportQuestion question) {
        final String instructions = question.payload().path(INSTRUCTIONS).asText("").strip();
        if (question.type() != ItemType.OPEN_ANSWER || instructions.isEmpty()
                || MoodleQuestionMapper.ESSAY_INSTRUCTIONS.equals(instructions)) {
            return question.statement();
        }
        return question.statement() + "\n\n" + instructions;
    }

    /**
     * Agrega la variante sin tildes que acepta HU41; conserva orden y evita respuestas repetidas.
     * @param question pregunta de respuesta corta
     * @return originales y variantes sin marcas Unicode, recortadas como en la correccion
     */
    static List<String> moodleAnswers(final ItemExportQuestion question) {
        final Set<String> answers = new LinkedHashSet<>();
        for (final JsonNode answer : question.criterion().path("answers")) {
            final String original = answer.asText().trim();
            answers.add(original);
            answers.add(DIACRITICS.matcher(Normalizer.normalize(original, Normalizer.Form.NFD)).replaceAll(""));
        }
        return List.copyOf(answers);
    }

    /**
     * Construye el rechazo de una pregunta: la exportacion la deja afuera y la verificacion muestra su motivo.
     * @param question pregunta incompatible
     * @param format formato destino
     * @param reason motivo para el docente
     * @return error con alternativa JSON
     */
    static TheoryException rejected(final ItemExportQuestion question, final String format, final String reason) {
        return new TheoryException(TheoryErrorCode.THEORY_ITEM_EXPORT_NOT_REPRESENTABLE,
                "format: item_export.not_representable; item_id: " + question.itemId() + "; " + reason
                        + "; Elegí JSON para exportar todos los tipos de preguntas",
                Map.of("itemId", question.itemId(), "format", format, "alternative", "json", REASON, reason));
    }
}
