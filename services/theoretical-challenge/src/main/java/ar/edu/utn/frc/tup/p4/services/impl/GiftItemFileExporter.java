package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** HU114 CA3 - GIFT Moodle en texto plano; escapa tambien los metacaracteres de preguntas de programacion. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class GiftItemFileExporter implements ItemFileExporter {
    /** Nombre canonico del formato en la descarga y en los errores. */
    private static final String FORMAT_NAME = "gift";
    /** Solo los metacaracteres que Moodle desescapa; % y [] no admiten barra de escape. */
    private static final String SPECIAL = "\\~=#{}:";
    /** Evita interpretar porcentajes iniciales como puntajes y corchetes como un cambio de formato. */
    private static final String PLAIN_TEXT = "[plain]";
    /** Moodle detecta emparejamiento por esta secuencia antes de leer las respuestas cortas. */
    private static final String MATCHING_SEPARATOR = "->";
    /** Placeholders internos del lector Moodle que no se pueden representar literalmente en GIFT. */
    private static final List<String> RESERVED_PLACEHOLDERS =
            List.of("&&058;", "&&035;", "&&061;", "&&123;", "&&125;", "&&126;", "&&010", "&&092;");
    /** Reserva inicial por pregunta; el buffer crece si el enunciado lo necesita. */
    private static final int QUESTION_CAPACITY = 256;
    /** Comodin que Moodle no interpreta como texto literal de respuesta corta. */
    private static final String ANSWER_WILDCARD = "*";
    /** Un ensayo en GIFT son las llaves vacias: no lleva respuestas. */
    private static final String ESSAY_ANSWERS = "";
    /** Salto que GIFT representa dentro del texto mediante la secuencia escapada. */
    private static final char NEWLINE = '\n';

    /** @return extension GIFT */
    @Override
    public String format() {
        return FORMAT_NAME;
    }

    /** @return texto UTF-8 */
    @Override
    public String contentType() {
        return "text/plain;charset=UTF-8";
    }

    /**
     * @param questions preguntas autorizadas
     * @return preguntas separadas por una linea en blanco, como exige Moodle
     */
    @Override
    public byte[] export(final List<ItemExportQuestion> questions) {
        final StringBuilder output = new StringBuilder(questions.size() * QUESTION_CAPACITY);
        MoodleCategory current = MoodleCategory.NONE;
        for (final ItemExportQuestion question : questions) {
            ItemExportCompatibility.requireSimple(question, format());
            MoodleCategory.requireSeparable(question, format());
            current = category(output, current, question);
            output.append("::item_").append(question.itemId()).append("_v").append(question.versionNumber())
                    .append("::").append(PLAIN_TEXT).append(escaped(question, ItemExportCompatibility.moodleStatement(question)))
                    .append(" {");
            answers(output, question);
            output.append("}\n\n");
        }
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * La linea {@code $CATEGORY:} cuando la pregunta va a otra categoria que la anterior: como en Moodle, la categoria
     * vale para las preguntas que siguen, que es como la lee HU109.
     *
     * @param output   el archivo
     * @param current  la categoria de la pregunta anterior
     * @param question la pregunta que sigue
     * @return la categoria de la pregunta
     */
    private static MoodleCategory category(final StringBuilder output, final MoodleCategory current,
                                           final ItemExportQuestion question) {
        final MoodleCategory category = new MoodleCategory(question.category(), question.subcategory());
        if (!category.equals(current)) {
            output.append(GiftItemFileReader.CATEGORY).append(' ')
                    .append(MoodleCategory.pathOf(question.category(), question.subcategory())).append("\n\n");
        }
        return category;
    }

    private static void answers(final StringBuilder output, final ItemExportQuestion question) {
        switch (question.type()) {
            case TRUE_FALSE -> output.append(question.criterion().path("correct_value").asBoolean() ? "TRUE" : "FALSE");
            case MULTIPLE_CHOICE -> multipleChoice(output, question);
            case SHORT_ANSWER -> shortAnswer(output, question);
            case NUMERIC -> {
                final JsonNode criterion = question.criterion();
                output.append('#').append(criterion.path("expected_value").decimalValue().toPlainString());
                if (criterion.hasNonNull("tolerance")) {
                    output.append(':').append(criterion.path("tolerance").decimalValue().toPlainString());
                }
            }
            case OPEN_ANSWER -> output.append(ESSAY_ANSWERS);
            case MATCHING -> matching(output, question);
            default -> throw ItemExportCompatibility.rejected(question, FORMAT_NAME, "tipo no admitido por GIFT");
        }
    }

    /**
     * Emparejar como {@code =izquierda -> derecha}, y un distractor como {@code = -> derecha}. Solo la izquierda lleva
     * {@code [plain]}: Moodle no lee el formato en la derecha.
     *
     * @param output   el archivo
     * @param question la pregunta de emparejar
     */
    private static void matching(final StringBuilder output, final ItemExportQuestion question) {
        for (final MatchingAndOrdering.Pair pair : MatchingAndOrdering.pairsOf(question.criterion())) {
            output.append('=').append(PLAIN_TEXT).append(side(question, pair.left())).append(' ')
                    .append(MATCHING_SEPARATOR).append(' ').append(side(question, pair.right()));
        }
        for (final String distractor : MatchingAndOrdering.distractorsOf(question.payload(), question.criterion())) {
            output.append("= ").append(MATCHING_SEPARATOR).append(' ').append(side(question, distractor));
        }
    }

    private static String side(final ItemExportQuestion question, final String text) {
        if (text.contains(MATCHING_SEPARATOR)) {
            throw ItemExportCompatibility.rejected(question, FORMAT_NAME, "un elemento contiene la flecha -> de los pares");
        }
        return escaped(question, text);
    }

    private static void shortAnswer(final StringBuilder output, final ItemExportQuestion question) {
        for (final String answer : ItemExportCompatibility.moodleAnswers(question)) {
            if (answer.contains(ANSWER_WILDCARD) || answer.contains(MATCHING_SEPARATOR)) {
                throw ItemExportCompatibility.rejected(question, FORMAT_NAME,
                        "GIFT interpreta * o -> como sintaxis especial en respuesta corta");
            }
            output.append('=').append(PLAIN_TEXT).append(escaped(question, answer));
        }
    }

    private static void multipleChoice(final StringBuilder output, final ItemExportQuestion question) {
        final JsonNode options = question.payload().path("options");
        final int correct = question.criterion().path("correct_index").asInt();
        for (int index = 0; index < options.size(); index++) {
            output.append(index == correct ? '=' : '~').append(PLAIN_TEXT).append(escaped(question, options.get(index).asText()));
        }
    }

    private static String escaped(final ItemExportQuestion question, final String text) {
        if (!text.equals(text.trim())) {
            throw ItemExportCompatibility.rejected(question, FORMAT_NAME, "el lector GIFT recorta espacios de borde");
        }
        if (RESERVED_PLACEHOLDERS.stream().anyMatch(text::contains)) {
            throw ItemExportCompatibility.rejected(question, FORMAT_NAME,
                    "el texto contiene una secuencia reservada por el lector GIFT de Moodle");
        }
        final StringBuilder result = new StringBuilder();
        for (final char character : text.replace("\r\n", "\n").replace('\r', '\n').toCharArray()) {
            if (character == NEWLINE) {
                result.append("\\n");
            } else {
                if (SPECIAL.indexOf(character) >= 0) {
                    result.append('\\');
                }
                result.append(character);
            }
        }
        return result.toString();
    }
}
