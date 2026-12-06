package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import ar.edu.utn.frc.tup.p4.services.impl.ItemRowMapper.NumberNotation;
import ar.edu.utn.frc.tup.p4.services.impl.MoodleQuestion.MoodleAnswer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * HU109 - Lleva una pregunta de Moodle a su equivalente del banco, o dice por que no se puede (CA2).
 *
 * <table>
 *   <caption>Correspondencia de tipos</caption>
 *   <tr><th>Moodle</th><th>Banco</th></tr>
 *   <tr><td>{@code multichoice} de una correcta</td><td>{@code MULTIPLE_CHOICE}</td></tr>
 *   <tr><td>{@code truefalse}</td><td>{@code TRUE_FALSE}</td></tr>
 *   <tr><td>{@code shortanswer}: las respuestas con 100 %</td><td>{@code SHORT_ANSWER}</td></tr>
 *   <tr><td>{@code numerical}: una respuesta con su tolerancia</td><td>{@code NUMERIC}</td></tr>
 *   <tr><td>{@code essay}</td><td>{@code OPEN_ANSWER}</td></tr>
 *   <tr><td>{@code matching}: los pares; uno sin izquierda es un distractor</td><td>{@code MATCHING}</td></tr>
 *   <tr><td>{@code ordering} de todo o nada, con todas las respuestas</td><td>{@code ORDERING}</td></tr>
 * </table>
 *
 * <p>No se aproxima: una pregunta que se importa distinta de como esta en Moodle corregiria distinto a los alumnos.
 * Por eso se rechazan, con su motivo, las varias correctas, las fracciones parciales o negativas, las varias
 * respuestas numericas, las imagenes o archivos, la respuesta corta que distingue mayusculas o usa comodines (el banco
 * no hace ninguna de las dos cosas) y los tipos sin equivalente. Las respuestas que valen 0 % de una respuesta corta o
 * numerica no cambian la nota (todo lo que no acierta vale 0) y se ignoran.</p>
 *
 * <p>El pedido se arma con {@link ItemRowMapper#requestOf}, con la misma forma que una fila de planilla: la misma
 * pregunta da el mismo origin desde un CSV, un XLSX, Moodle XML o GIFT (escenario 4).</p>
 */
final class MoodleQuestionMapper {

    /** Una opcion multiple con mas de una correcta, o que Moodle marca como de varias respuestas. */
    static final String MULTIPLE_CORRECT = "item_import.moodle.multiple_correct";

    /**
     * Una opcion multiple que Moodle corrige en el modo de varias respuestas, aunque tenga una sola correcta: ahi el
     * alumno puede marcar varias opciones, y si las incorrectas valen 0 % no pierde nada por marcar todas. El banco
     * corrige una sola opcion elegida, asi que no es la misma pregunta.
     */
    static final String MULTIPLE_ANSWER_MODE = "item_import.moodle.multiple_answer_mode";

    /** Una respuesta que vale una parte (50 %) o resta (-33 %). */
    static final String PARTIAL_CREDIT = "item_import.moodle.partial_credit";

    /** Una numerica con mas de una respuesta que da puntos. */
    static final String MULTIPLE_NUMERIC = "item_import.moodle.multiple_numeric";

    /** Una imagen o un archivo en el enunciado o en una respuesta. */
    static final String EMBEDDED_FILE = "item_import.moodle.embedded_file";

    /** Una respuesta corta que distingue mayusculas y minusculas. */
    static final String CASE_SENSITIVE = "item_import.moodle.case_sensitive";

    /** Un ordenar de Moodle que pide ordenar solo algunas de sus respuestas: es otra pregunta que la del banco. */
    static final String ORDERING_SUBSET = "item_import.moodle.ordering_subset";

    /** Una respuesta corta con el comodin {@code *}. */
    static final String WILDCARD = "item_import.moodle.wildcard";

    /**
     * La consigna de un ensayo importado. El banco la exige y Moodle no tiene una aparte: la consigna va dentro
     * del enunciado.
     */
    static final String ESSAY_INSTRUCTIONS = "Escribí tu respuesta.";

    /** El campo de un problema de la pregunta entera. */
    static final String WHOLE_QUESTION = "row";

    /** El prefijo de los campos de la clave. */
    private static final String CRITERION_PREFIX = "criterion.";

    /** Cuantas respuestas correctas admite una opcion multiple o una numerica. */
    private static final int ONE = 1;

    /** El campo del tipo. */
    private static final String TYPE_FIELD = "type";

    /** El campo de la opcion correcta. */
    private static final String CORRECT_INDEX_FIELD = CRITERION_PREFIX + ItemRowMapper.CRITERION_CORRECT_INDEX;

    /** El campo de las respuestas aceptadas. */
    private static final String ANSWERS_FIELD = CRITERION_PREFIX + ItemRowMapper.CRITERION_ANSWERS;

    /** El campo del valor esperado. */
    private static final String EXPECTED_FIELD = CRITERION_PREFIX + ItemRowMapper.CRITERION_EXPECTED_VALUE;

    /** El campo de la tolerancia. */
    private static final String TOLERANCE_FIELD = CRITERION_PREFIX + ItemRowMapper.TOLERANCE;

    /** El campo de la clave entera. */
    private static final String CRITERION_FIELD = "criterion";

    /** El campo del enunciado. */
    private static final String STATEMENT_FIELD = "statement";

    /** La clave de la rubrica de una abierta. */
    private static final String RUBRIC = "rubric";

    /** Un {@code *} sin la barra con la que Moodle lo escapa: el comodin de la respuesta corta. */
    private static final Pattern UNESCAPED_STAR = Pattern.compile("(?<!\\\\)\\*");

    /** Para armar el payload y el criterio. */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private MoodleQuestionMapper() {
    }

    /**
     * Arma el pedido de alta de una pregunta de Moodle, o dice por que no se puede.
     *
     * @param question la pregunta como la leyo su formato
     * @return la entrada con el pedido y el nombre, o con el problema
     */
    static FileEntry map(final MoodleQuestion question) {
        if (question.problem() != null) {
            return rejected(question, WHOLE_QUESTION, question.problem());
        }
        if (question.embedsFile()) {
            return rejected(question, STATEMENT_FIELD, EMBEDDED_FILE);
        }
        return switch (question.kind()) {
            case MoodleQuestion.MULTICHOICE -> multipleChoice(question);
            case MoodleQuestion.TRUEFALSE -> trueFalse(question);
            case MoodleQuestion.SHORTANSWER -> shortAnswer(question);
            case MoodleQuestion.NUMERICAL -> numeric(question);
            case MoodleQuestion.ESSAY -> essay(question);
            case MoodleQuestion.MATCHING -> matching(question);
            case MoodleQuestion.ORDERING -> ordering(question);
            default -> rejected(question, TYPE_FIELD, ItemRowMapper.TYPE_NOT_SUPPORTED);
        };
    }

    private static FileEntry multipleChoice(final MoodleQuestion question) {
        // Varias correctas se escriben con pesos (50 % y 50 %): el motivo para el profesor es que son varias.
        if (scoring(question.answers()) > ONE) {
            return rejected(question, CORRECT_INDEX_FIELD, MULTIPLE_CORRECT);
        }
        if (!question.single()) {
            return rejected(question, CRITERION_FIELD, MULTIPLE_ANSWER_MODE);
        }
        if (hasPartialCredit(question.answers())) {
            return rejected(question, CRITERION_FIELD, PARTIAL_CREDIT);
        }
        final List<MoodleAnswer> correct = question.answers().stream().filter(answer -> isFull(answer)).toList();
        final ObjectNode payload = NODES.objectNode();
        final ArrayNode options = payload.putArray(ItemRowMapper.OPTIONS);
        question.answers().forEach(answer -> options.add(answer.text()));
        final ObjectNode criterion = NODES.objectNode();
        // Sin correcta queda sin indice, y el alta lo rechaza con su regla (correct_index_required).
        if (!correct.isEmpty()) {
            criterion.put(ItemRowMapper.CRITERION_CORRECT_INDEX, question.answers().indexOf(correct.getFirst()));
        }
        return built(question, ItemType.MULTIPLE_CHOICE, payload, criterion);
    }

    private static FileEntry trueFalse(final MoodleQuestion question) {
        if (hasPartialCredit(question.answers())) {
            return rejected(question, CRITERION_FIELD, PARTIAL_CREDIT);
        }
        final ObjectNode criterion = NODES.objectNode();
        question.answers().stream()
                .filter(answer -> isFull(answer))
                .findFirst()
                .ifPresent(answer -> criterion.put(ItemRowMapper.CORRECT_VALUE,
                        Boolean.parseBoolean(answer.text().strip().toLowerCase(Locale.ROOT))));
        return built(question, ItemType.TRUE_FALSE, NODES.objectNode(), criterion);
    }

    private static FileEntry shortAnswer(final MoodleQuestion question) {
        if (question.caseSensitive()) {
            return rejected(question, ANSWERS_FIELD, CASE_SENSITIVE);
        }
        if (hasPartialCredit(question.answers())) {
            return rejected(question, CRITERION_FIELD, PARTIAL_CREDIT);
        }
        final List<MoodleAnswer> accepted = question.answers().stream().filter(answer -> isFull(answer)).toList();
        if (accepted.stream().anyMatch(answer -> UNESCAPED_STAR.matcher(answer.text()).find())) {
            return rejected(question, ANSWERS_FIELD, WILDCARD);
        }
        final ObjectNode criterion = NODES.objectNode();
        final ArrayNode answers = criterion.putArray(ItemRowMapper.CRITERION_ANSWERS);
        accepted.forEach(answer -> answers.add(answer.text().replace("\\*", "*").strip()));
        return built(question, ItemType.SHORT_ANSWER, NODES.objectNode(), criterion);
    }

    private static FileEntry numeric(final MoodleQuestion question) {
        if (scoring(question.answers()) > ONE) {
            return rejected(question, EXPECTED_FIELD, MULTIPLE_NUMERIC);
        }
        if (hasPartialCredit(question.answers())) {
            return rejected(question, CRITERION_FIELD, PARTIAL_CREDIT);
        }
        final List<MoodleAnswer> full = question.answers().stream().filter(answer -> isFull(answer)).toList();
        final ObjectNode criterion = NODES.objectNode();
        if (full.isEmpty()) {
            return built(question, ItemType.NUMERIC, NODES.objectNode(), criterion);
        }
        final MoodleAnswer answer = full.getFirst();
        // GIFT y Moodle XML escriben siempre con punto decimal y sin separador de miles.
        final Optional<BigDecimal> expected = NumberNotation.DECIMAL_POINT.read(answer.text().strip());
        if (expected.isEmpty()) {
            return rejected(question, EXPECTED_FIELD, ItemRowMapper.NUMBER_INVALID);
        }
        final String written = answer.tolerance().isBlank() ? "0" : answer.tolerance().strip();
        final Optional<BigDecimal> tolerance = NumberNotation.DECIMAL_POINT.read(written);
        if (tolerance.isEmpty()) {
            return rejected(question, TOLERANCE_FIELD, ItemRowMapper.NUMBER_INVALID);
        }
        criterion.put(ItemRowMapper.CRITERION_EXPECTED_VALUE, expected.get());
        criterion.put(ItemRowMapper.TOLERANCE, tolerance.get());
        return built(question, ItemType.NUMERIC, NODES.objectNode(), criterion);
    }

    /**
     * Moodle corrige emparejar con una parte por cada par acertado, igual que el banco (HU32), asi que no hay
     * nada que rechazar por la correccion.
     *
     * @param question la pregunta de Moodle
     * @return la entrada con el pedido
     */
    private static FileEntry matching(final MoodleQuestion question) {
        final List<MatchingAndOrdering.Pair> pairs = new ArrayList<>();
        final List<String> distractors = new ArrayList<>();
        for (final MatchingAndOrdering.Pair pair : question.pairs()) {
            if (pair.left().isBlank()) {
                distractors.add(pair.right());
            } else {
                pairs.add(pair);
            }
        }
        final ObjectNode payload = NODES.objectNode();
        final ObjectNode criterion = NODES.objectNode();
        MatchingAndOrdering.matching(pairs, distractors, payload, criterion);
        return built(question, ItemType.MATCHING, payload, criterion);
    }

    private static FileEntry ordering(final MoodleQuestion question) {
        final ObjectNode payload = NODES.objectNode();
        final ObjectNode criterion = NODES.objectNode();
        MatchingAndOrdering.ordering(question.answers().stream().map(MoodleAnswer::text).toList(), payload, criterion);
        return built(question, ItemType.ORDERING, payload, criterion);
    }

    private static FileEntry essay(final MoodleQuestion question) {
        final ObjectNode payload = NODES.objectNode();
        payload.put(ItemRowMapper.INSTRUCTIONS, ESSAY_INSTRUCTIONS);
        // La informacion para quien corrige es la rubrica del banco (HU91 la usa para sugerir la nota).
        JsonNode criterion = null;
        if (question.graderInfo() != null && !question.graderInfo().isBlank()) {
            criterion = NODES.objectNode().put(RUBRIC, question.graderInfo());
        }
        return FileEntry.named(question.position(),
                ItemRowMapper.requestOf(ItemType.OPEN_ANSWER, question.statement(), payload, criterion),
                question.name());
    }

    private static FileEntry built(final MoodleQuestion question, final ItemType type, final ObjectNode payload,
                                   final JsonNode criterion) {
        return FileEntry.named(question.position(),
                ItemRowMapper.requestOf(type, question.statement(), payload, criterion), question.name());
    }

    private static FileEntry rejected(final MoodleQuestion question, final String field, final String rule) {
        return new FileEntry(question.position(), null,
                List.of(new RowProblem(question.position(), field, rule, question.name())), question.name());
    }

    /**
     * Cuantas respuestas dan puntos, enteros o en parte.
     *
     * @param answers las respuestas
     * @return las que valen mas de 0 %
     */
    private static long scoring(final List<MoodleAnswer> answers) {
        return answers.stream().filter(answer -> answer.fraction().signum() > 0).count();
    }

    private static boolean isFull(final MoodleAnswer answer) {
        return answer.fraction().compareTo(MoodleQuestion.FULL_CREDIT) == 0;
    }

    /**
     * Si alguna respuesta vale una parte o resta: el banco solo sabe de correcta (100 %) e incorrecta (0 %).
     *
     * @param answers las respuestas
     * @return {@code true} si alguna no vale ni 0 ni 100
     */
    private static boolean hasPartialCredit(final List<MoodleAnswer> answers) {
        return answers.stream().anyMatch(answer -> answer.fraction().signum() != 0 && !isFull(answer));
    }
}
