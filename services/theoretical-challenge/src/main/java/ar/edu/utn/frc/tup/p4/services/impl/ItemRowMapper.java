package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.models.DeferredItemType;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * HU93 (spike) - Convierte una fila de una planilla de importacion en el pedido de alta de una pregunta.
 *
 * <p>Lo usan todos los formatos de planilla ({@link TabularItemFileReader}): las columnas son las mismas en
 * un CSV o en un XLSX. No valida las reglas de cada tipo: arma el {@code payload} y el {@code criterion} con
 * la misma forma que manda el front al banco, y las reglas las aplica despues el mismo validador del alta
 * manual ({@code ItemPayloadConsistentValidator}). Asi una fila nunca acepta algo que el alta rechaza. Aca
 * solo se rechaza lo que no se puede ni armar: un tipo que no existe, uno diferido (HU13), uno que la
 * planilla no sabe expresar o un numero mal escrito para la convencion del archivo.</p>
 *
 * <p>Las columnas son contrato, asi que van en ingles y en snake_case, con un solo nombre cada una
 * (politica de campo unico, HU #7289).</p>
 */
final class ItemRowMapper {

    /** El tipo de la pregunta, exactamente como un valor de {@link ItemType}. */
    static final String TYPE = "type";

    /** El enunciado. */
    static final String STATEMENT = "statement";

    /** El prefijo de las columnas de opciones: {@code option_1} a {@code option_6}. */
    static final String OPTION_PREFIX = "option_";

    /** Cuantas opciones admite una fila. */
    static final int MAX_OPTIONS = 6;

    /** La opcion correcta de una opcion multiple, contando desde 1 como la ve el profesor. */
    static final String CORRECT_OPTION = "correct_option";

    /** La respuesta de un verdadero/falso: {@code true} o {@code false}. */
    static final String CORRECT_VALUE = "correct_value";

    /** Las respuestas aceptadas de una respuesta corta, separadas por {@value #ANSWER_SEPARATOR}. */
    static final String ACCEPTED_ANSWERS = "accepted_answers";

    /** El valor esperado de una numerica. */
    static final String NUMERIC_ANSWER = "numeric_answer";

    /** La tolerancia de una numerica. */
    static final String TOLERANCE = "tolerance";

    /** Las instrucciones de una respuesta abierta. */
    static final String INSTRUCTIONS = "instructions";

    /** Los pares de un emparejar, {@code izquierda -> derecha}, separados por {@value #ANSWER_SEPARATOR}. */
    static final String MATCHING_PAIRS = "matching_pairs";

    /** Los distractores de un emparejar: elementos de la derecha sin par, separados por {@value #ANSWER_SEPARATOR}. */
    static final String MATCHING_DISTRACTORS = "matching_distractors";

    /** Los elementos de un ordenar en el orden correcto, separados por {@value #ANSWER_SEPARATOR}. */
    static final String ORDERING_ITEMS = "ordering_items";

    /** Separa los dos lados de un par de emparejar, como en GIFT. */
    static final String PAIR_SEPARATOR = "->";

    /** Un par de {@code matching_pairs} sin {@value #PAIR_SEPARATOR}. */
    static final String MATCHING_PAIRS_INVALID = "item_import.matching_pairs.invalid";

    /** La categoria del banco donde va la pregunta; opcional, y si no existe la importacion la crea. */
    static final String CATEGORY = "category";

    /** La subcategoria dentro de {@link #CATEGORY}; opcional, y sin categoria no se admite. */
    static final String SUBCATEGORY = "subcategory";

    /** El campo que agrupa {@code option_1..option_6} en los errores. */
    static final String OPTIONS = "options";

    /** Separa las respuestas aceptadas dentro de una celda. */
    static final String ANSWER_SEPARATOR = "|";

    /** Todas las columnas que reconoce la planilla. */
    static final Set<String> COLUMNS = allColumns();

    /** Los tipos que una fila sabe expresar. */
    static final Set<ItemType> SUPPORTED_TYPES = ItemFileTypes.SPREADSHEET;

    /** La posicion del origin: el archivo no tiene el pedido y la posicion de HU84, solo el contenido. */
    static final int ORIGIN_POSITION = 1;

    /** El tipo vacio: el mismo codigo que el alta manual. */
    static final String TYPE_REQUIRED = "item.type.required";

    /** Un tipo diferido: el mismo codigo que el alta manual (HU13). */
    static final String TYPE_DEFERRED = "item.type.deferred";

    /** Un texto que no es ningun {@link ItemType}. */
    static final String TYPE_UNKNOWN = "item_import.type.unknown";

    /** Un tipo del banco que no entra en una fila (calculadas, arrastrar, cloze, unir...). */
    static final String TYPE_NOT_SUPPORTED = "item_import.type.not_supported";

    /** {@code correct_option} no es un numero entero. */
    static final String CORRECT_OPTION_INVALID = "item_import.correct_option.invalid";

    /** {@code correct_value} no es {@code true} ni {@code false}. */
    static final String CORRECT_VALUE_INVALID = "item_import.correct_value.invalid";

    /** Un numero que no esta escrito como en la convencion del archivo. */
    static final String NUMBER_INVALID = "item_import.number.invalid";

    /** La clave del criterio de una opcion multiple: el indice de la correcta, desde 0. */
    static final String CRITERION_CORRECT_INDEX = "correct_index";

    /** La clave del criterio de una respuesta corta: las respuestas aceptadas. */
    static final String CRITERION_ANSWERS = "answers";

    /** La clave del criterio de una numerica: el valor esperado. */
    static final String CRITERION_EXPECTED_VALUE = "expected_value";

    /** Como nombra el validador del alta un campo del payload. */
    private static final String PAYLOAD = "payload.";

    /** Como nombra el validador del alta un campo del criterio. */
    private static final String CRITERION = "criterion.";

    /**
     * De donde sale cada campo del alta, para nombrar en el error la columna que el profesor ve
     * en su planilla y no el campo interno del JSON.
     */
    private static final Map<String, String> COLUMN_OF_FIELD = Map.ofEntries(
            Map.entry(PAYLOAD + OPTIONS, OPTIONS),
            Map.entry(CRITERION + CRITERION_CORRECT_INDEX, CORRECT_OPTION),
            Map.entry(CRITERION + CORRECT_VALUE, CORRECT_VALUE),
            Map.entry(CRITERION + CRITERION_ANSWERS, ACCEPTED_ANSWERS),
            Map.entry(CRITERION + CRITERION_EXPECTED_VALUE, NUMERIC_ANSWER),
            Map.entry(CRITERION + TOLERANCE, TOLERANCE),
            Map.entry(PAYLOAD + INSTRUCTIONS, INSTRUCTIONS),
            Map.entry(CRITERION + OpenAnswerColumns.RUBRIC, OpenAnswerColumns.RUBRIC),
            Map.entry(PAYLOAD + MatchingAndOrdering.LEFT, MATCHING_PAIRS),
            Map.entry(PAYLOAD + MatchingAndOrdering.RIGHT, MATCHING_DISTRACTORS),
            Map.entry(CRITERION + MatchingAndOrdering.PAIRS, MATCHING_PAIRS),
            Map.entry(PAYLOAD + MatchingAndOrdering.ITEMS, ORDERING_ITEMS),
            Map.entry(CRITERION + MatchingAndOrdering.ORDER, ORDERING_ITEMS));

    /** Para armar el payload y el criterio de cada fila. */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private ItemRowMapper() {
    }

    /**
     * Arma el pedido de alta de una fila, o dice por que no se pudo.
     *
     * @param rowNumber el numero de fila en la planilla, contando el encabezado como 1
     * @param cells     las celdas de la fila por nombre de columna
     * @param numbers   como escribe los numeros el formato de la planilla
     * @return la entrada con el pedido listo para validar, o con los problemas de la fila
     */
    static FileEntry map(final long rowNumber, final Map<String, String> cells, final NumberNotation numbers) {
        // La categoria, el tipo y el enunciado viajan tambien en una fila rechazada, para que la previsualizacion
        // la muestre y el profesor la reconozca.
        return question(rowNumber, cells, numbers).shownAs(cell(cells, TYPE), cell(cells, STATEMENT))
                .inCategory(cell(cells, CATEGORY), cell(cells, SUBCATEGORY));
    }

    private static FileEntry question(final long rowNumber, final Map<String, String> cells, final NumberNotation numbers) {
        final String rawType = cell(cells, TYPE);
        if (rawType.isEmpty()) {
            return rejected(rowNumber, TYPE, TYPE_REQUIRED);
        }
        if (DeferredItemType.named(rawType).isPresent()) {
            return rejected(rowNumber, TYPE, TYPE_DEFERRED);
        }
        final Optional<ItemType> type = Arrays.stream(ItemType.values())
                .filter(candidate -> candidate.name().equals(rawType))
                .findFirst();
        if (type.isEmpty()) {
            return rejected(rowNumber, TYPE, TYPE_UNKNOWN);
        }
        if (!SUPPORTED_TYPES.contains(type.get())) {
            return rejected(rowNumber, TYPE, TYPE_NOT_SUPPORTED);
        }
        final List<RowProblem> problems = new ArrayList<>();
        final ObjectNode payload = NODES.objectNode();
        final ObjectNode criterion = NODES.objectNode();
        switch (type.get()) {
            case MULTIPLE_CHOICE -> multipleChoice(rowNumber, cells, payload, criterion, problems);
            case TRUE_FALSE -> trueFalse(rowNumber, cells, criterion, problems);
            case SHORT_ANSWER -> shortAnswer(cells, criterion);
            case NUMERIC -> numeric(rowNumber, cells, numbers, criterion, problems);
            case OPEN_ANSWER -> {
                payload.put(INSTRUCTIONS, cell(cells, INSTRUCTIONS));
                OpenAnswerColumns.readRubric(cell(cells, OpenAnswerColumns.RUBRIC), criterion);
            }
            case MATCHING -> matching(rowNumber, cells, payload, criterion, problems);
            case ORDERING -> MatchingAndOrdering.ordering(listOf(cell(cells, ORDERING_ITEMS)), payload, criterion);
            // SUPPORTED_TYPES ya dejo afuera al resto: llegar aca es un error de programacion.
            default -> throw new IllegalStateException("tipo sin armado de fila: " + type.get());
        }
        final Optional<Boolean> aiCorrection = OpenAnswerColumns.readAiCorrection(rowNumber,
                cell(cells, OpenAnswerColumns.AI_CORRECTION), problems);
        if (!problems.isEmpty()) {
            return FileEntry.rejected(rowNumber, problems);
        }
        // Una abierta sin rubrica no lleva criterio, como en el alta manual.
        final JsonNode criterionOrNull = type.get() == ItemType.OPEN_ANSWER && criterion.isEmpty() ? null : criterion;
        final ItemRequestDto request = requestOf(type.get(), cell(cells, STATEMENT), payload, criterionOrNull);
        aiCorrection.ifPresent(request::setAiCorrection);
        return FileEntry.of(rowNumber, request);
    }

    /**
     * El pedido de alta de una pregunta de un archivo, con su origin calculado del contenido.
     *
     * <p>HU109: lo usan tambien los lectores de Moodle. Como el origin sale del pedido armado, la misma pregunta da
     * el mismo origin venga de una planilla, de Moodle XML o de GIFT, y no se importa dos veces.</p>
     *
     * @param type      el tipo
     * @param statement el enunciado, sin espacios en los bordes
     * @param payload   el payload armado
     * @param criterion el criterio armado, o {@code null}
     * @return el pedido listo para validar
     */
    static ItemRequestDto requestOf(final ItemType type, final String statement, final ObjectNode payload,
                                    final JsonNode criterion) {
        return ItemRequestDto.builder()
                .type(type)
                .statement(statement)
                .payload(payload)
                .criterion(criterion)
                // Sin cohorte y marcado FILE: un archivo no viene de un pedido de generacion, asi que Tema 07 no
                // conoce este origin y la sugerencia de HU91 se pide por enunciado, si se pide (HU108).
                .origin(new ItemOriginDto(originOf(type, statement, payload, criterion), ORIGIN_POSITION,
                        null, ItemOriginSource.FILE))
                .build();
    }

    /**
     * La columna que corresponde a un campo del alta, para el mensaje de error.
     *
     * @param field el campo como lo nombra el validador ({@code criterion.correct_index})
     * @return la columna de la planilla, o el mismo campo si no sale de ninguna
     */
    static String columnOf(final String field) {
        return COLUMN_OF_FIELD.getOrDefault(field, field);
    }

    /**
     * El origin de una pregunta importada: un identificador que sale solo de su contenido.
     *
     * <p>HU84 evita los repetidos por {@code (pedido de generacion, posicion)}. Un archivo no tiene
     * ese pedido, asi que el identificador se calcula del tipo, el enunciado, el payload y el criterio:
     * la misma pregunta da siempre el mismo origin, venga del archivo y del formato que venga, y el indice
     * {@code ux_items_author_origin} de HU84 la frena igual que a un doble clic. Lo que no detecta es una
     * pregunta cargada a mano, que no tiene origin (decision del spike).</p>
     *
     * @param type      el tipo
     * @param statement el enunciado, sin espacios en los bordes
     * @param payload   el payload armado
     * @param criterion el criterio armado, o {@code null}
     * @return un UUID estable para ese contenido
     */
    static UUID originOf(final ItemType type, final String statement, final JsonNode payload,
                         final JsonNode criterion) {
        final String content = String.join("\n", "HU93", type.name(), statement, payload.toString(),
                criterion == null ? "" : criterion.toString());
        return UUID.nameUUIDFromBytes(content.getBytes(StandardCharsets.UTF_8));
    }

    private static void multipleChoice(final long rowNumber, final Map<String, String> cells, final ObjectNode payload,
                                       final ObjectNode criterion, final List<RowProblem> problems) {
        final ArrayNode options = payload.putArray(OPTIONS);
        for (int index = 1; index <= MAX_OPTIONS; index++) {
            final String option = cell(cells, OPTION_PREFIX + index);
            if (!option.isEmpty()) {
                options.add(option);
            }
        }
        final String correct = cell(cells, CORRECT_OPTION);
        if (correct.isEmpty()) {
            return;
        }
        try {
            // El profesor cuenta desde 1; el banco guarda el indice desde 0.
            criterion.put(CRITERION_CORRECT_INDEX, Integer.parseInt(correct) - 1);
        } catch (NumberFormatException notANumber) {
            problems.add(new RowProblem(rowNumber, CORRECT_OPTION, CORRECT_OPTION_INVALID));
        }
    }

    private static void trueFalse(final long rowNumber, final Map<String, String> cells, final ObjectNode criterion,
                                  final List<RowProblem> problems) {
        final String value = cell(cells, CORRECT_VALUE).toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return;
        }
        if ("true".equals(value) || "false".equals(value)) {
            criterion.put(CORRECT_VALUE, Boolean.parseBoolean(value));
        } else {
            problems.add(new RowProblem(rowNumber, CORRECT_VALUE, CORRECT_VALUE_INVALID));
        }
    }

    private static void shortAnswer(final Map<String, String> cells, final ObjectNode criterion) {
        final ArrayNode answers = criterion.putArray(CRITERION_ANSWERS);
        listOf(cell(cells, ACCEPTED_ANSWERS)).forEach(answers::add);
    }

    /**
     * Un emparejar: cada elemento de {@code matching_pairs} es {@code izquierda -> derecha}.
     *
     * @param rowNumber el numero de fila en la planilla
     * @param cells     las celdas de la fila
     * @param payload   donde se ponen los dos lados
     * @param criterion donde se ponen los pares
     * @param problems  donde se anota un par mal escrito
     */
    private static void matching(final long rowNumber, final Map<String, String> cells, final ObjectNode payload,
                                 final ObjectNode criterion, final List<RowProblem> problems) {
        final List<MatchingAndOrdering.Pair> pairs = new ArrayList<>();
        for (final String pair : listOf(cell(cells, MATCHING_PAIRS))) {
            final int arrow = pair.indexOf(PAIR_SEPARATOR);
            if (arrow < 0 || pair.indexOf(PAIR_SEPARATOR, arrow + PAIR_SEPARATOR.length()) >= 0) {
                // Sin la flecha, o con mas de una, no se sabe que es izquierda y que es derecha: adivinar cambiaria
                // la clave.
                problems.add(new RowProblem(rowNumber, MATCHING_PAIRS, MATCHING_PAIRS_INVALID));
                return;
            }
            pairs.add(new MatchingAndOrdering.Pair(pair.substring(0, arrow).strip(),
                    pair.substring(arrow + PAIR_SEPARATOR.length()).strip()));
        }
        MatchingAndOrdering.matching(pairs, listOf(cell(cells, MATCHING_DISTRACTORS)), payload, criterion);
    }

    /**
     * Los elementos de una celda separados por {@value #ANSWER_SEPARATOR}, recortados y sin los vacios.
     *
     * @param value la celda
     * @return los elementos, en orden
     */
    private static List<String> listOf(final String value) {
        return Arrays.stream(value.split("\\" + ANSWER_SEPARATOR))
                .map(String::strip)
                .filter(element -> !element.isEmpty())
                .toList();
    }

    private static void numeric(final long rowNumber, final Map<String, String> cells, final NumberNotation numbers,
                                final ObjectNode criterion, final List<RowProblem> problems) {
        number(rowNumber, cells, NUMERIC_ANSWER, numbers, problems)
                .ifPresent(value -> criterion.put(CRITERION_EXPECTED_VALUE, value));
        number(rowNumber, cells, TOLERANCE, numbers, problems).ifPresent(value -> criterion.put(TOLERANCE, value));
    }

    /**
     * Un numero de una celda, leido con la convencion del archivo.
     *
     * <p>Es la respuesta esperada de una numerica: leerlo con la convencion equivocada corregiria mal a todos los
     * alumnos sin que nadie se entere. Por eso lo que no esta escrito exactamente como en esa convencion se
     * rechaza, en lugar de adivinar.</p>
     *
     * @param rowNumber el numero de fila en la planilla
     * @param cells     las celdas de la fila
     * @param column    la columna del numero
     * @param numbers   la convencion del archivo
     * @param problems  donde se anota el problema si no se puede leer
     * @return el numero, o vacio si la celda esta vacia o no se puede leer
     */
    private static Optional<BigDecimal> number(final long rowNumber, final Map<String, String> cells,
                                               final String column, final NumberNotation numbers,
                                               final List<RowProblem> problems) {
        final String raw = cell(cells, column);
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        final Optional<BigDecimal> value = numbers.read(raw);
        if (value.isEmpty()) {
            problems.add(new RowProblem(rowNumber, column, NUMBER_INVALID));
        }
        return value;
    }

    private static FileEntry rejected(final long rowNumber, final String column, final String rule) {
        return FileEntry.rejected(rowNumber, List.of(new RowProblem(rowNumber, column, rule)));
    }

    private static String cell(final Map<String, String> cells, final String column) {
        final String value = cells.get(column);
        return value == null ? "" : value.trim();
    }

    private static Set<String> allColumns() {
        final List<String> columns = new ArrayList<>(List.of(TYPE, STATEMENT));
        for (int index = 1; index <= MAX_OPTIONS; index++) {
            columns.add(OPTION_PREFIX + index);
        }
        columns.addAll(List.of(CORRECT_OPTION, CORRECT_VALUE, ACCEPTED_ANSWERS, NUMERIC_ANSWER, TOLERANCE, INSTRUCTIONS,
                MATCHING_PAIRS, MATCHING_DISTRACTORS, ORDERING_ITEMS, CATEGORY, SUBCATEGORY, OpenAnswerColumns.RUBRIC,
                OpenAnswerColumns.AI_CORRECTION));
        return Set.copyOf(columns);
    }

    /**
     * Como escribe los numeros una planilla: que separador es el de miles y cual el decimal.
     *
     * <p>El separador de miles es opcional, pero si aparece tiene que agrupar de a tres cifras: {@code 1.00} en
     * espanol no es mil ni uno, y se rechaza. El decimal admite cualquier cantidad de cifras.</p>
     */
    enum NumberNotation {

        /** Espanol (Excel o LibreOffice con separador {@code ;}): {@code 1.234,56}, {@code 1.000} es mil. */
        DECIMAL_COMMA('.', ','),

        /**
         * Ingles (separador {@code ,}): {@code 1,234.56}, {@code 1,000} es mil. Tambien las celdas numericas de un
         * XLSX, que llegan sin separador de miles y con punto decimal.
         */
        DECIMAL_POINT(',', '.');

        /** El separador de miles de la convencion. */
        private final char grouping;

        /** El separador decimal de la convencion. */
        private final char decimal;

        /** Un numero bien escrito en la convencion: con o sin separador de miles, con o sin decimales. */
        private final Pattern wellFormed;

        NumberNotation(final char groupingSeparator, final char decimalSeparator) {
            this.grouping = groupingSeparator;
            this.decimal = decimalSeparator;
            final String group = Pattern.quote(String.valueOf(groupingSeparator));
            final String fraction = "(" + Pattern.quote(String.valueOf(decimalSeparator)) + "\\d+)?";
            this.wellFormed = Pattern.compile("[+-]?(\\d{1,3}(" + group + "\\d{3})+|\\d+)" + fraction);
        }

        /**
         * Lee un numero escrito en esta convencion.
         *
         * @param raw el texto de la celda, sin espacios en los bordes
         * @return el numero, o vacio si no esta escrito como en esta convencion
         */
        Optional<BigDecimal> read(final String raw) {
            if (!wellFormed.matcher(raw).matches()) {
                return Optional.empty();
            }
            final String plain = raw.replace(String.valueOf(grouping), "").replace(decimal, '.');
            return Optional.of(new BigDecimal(plain));
        }
    }
}
