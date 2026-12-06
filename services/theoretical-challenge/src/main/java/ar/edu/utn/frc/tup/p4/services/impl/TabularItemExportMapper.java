package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** HU114 - Las mismas columnas y limites del importador para exportar CSV o XLSX sin perdida. */
final class TabularItemExportMapper {
    /** Orden publico de las diecinueve columnas de importacion. */
    static final List<String> HEADER = headerColumns();

    /** BAN-02: columnas numericas, donde un {@code -} inicial es un signo y no se protege. */
    private static final Set<String> NUMERIC_COLUMNS =
            Set.of(ItemRowMapper.NUMERIC_ANSWER, ItemRowMapper.TOLERANCE, ItemRowMapper.CORRECT_OPTION);

    private TabularItemExportMapper() {
    }

    /**
     * Convierte una pregunta a las columnas que puede recuperar el importador.
     * @param question pregunta completa
     * @param format formato destino para los rechazos
     * @return celdas por nombre de columna
     */
    static Map<String, String> cellsOf(final ItemExportQuestion question, final String format) {
        ItemExportCompatibility.requireSimple(question, format);
        final Map<String, String> cells = new LinkedHashMap<>();
        cells.put(ItemRowMapper.TYPE, question.type().name());
        cells.put(ItemRowMapper.STATEMENT, question.statement());
        final JsonNode criterion = question.criterion();
        switch (question.type()) {
            case MULTIPLE_CHOICE -> {
                final JsonNode options = question.payload().path(ItemRowMapper.OPTIONS);
                for (int index = 0; index < options.size(); index++) {
                    final String option = options.get(index).asText();
                    if (option.isEmpty()) {
                        throw ItemExportCompatibility.rejected(question, format, "el lector de planillas descarta opciones vacias");
                    }
                    cells.put(ItemRowMapper.OPTION_PREFIX + (index + 1), option);
                }
                cells.put(ItemRowMapper.CORRECT_OPTION, Integer.toString(criterion.path("correct_index").asInt() + 1));
            }
            case TRUE_FALSE -> cells.put(ItemRowMapper.CORRECT_VALUE, criterion.path(ItemRowMapper.CORRECT_VALUE).asText());
            case SHORT_ANSWER -> {
                final List<String> answers = new ArrayList<>();
                for (final JsonNode answer : criterion.path("answers")) {
                    final String text = answer.asText();
                    if (text.contains(ItemRowMapper.ANSWER_SEPARATOR) || !text.equals(text.trim())) {
                        throw ItemExportCompatibility.rejected(question, format,
                                "una respuesta contiene el separador | o espacios de borde");
                    }
                    answers.add(text);
                }
                cells.put(ItemRowMapper.ACCEPTED_ANSWERS, String.join(ItemRowMapper.ANSWER_SEPARATOR, answers));
            }
            case NUMERIC -> {
                cells.put(ItemRowMapper.NUMERIC_ANSWER, criterion.path("expected_value").decimalValue().toPlainString());
                if (criterion.hasNonNull(ItemRowMapper.TOLERANCE)) {
                    cells.put(ItemRowMapper.TOLERANCE, criterion.path(ItemRowMapper.TOLERANCE).decimalValue().toPlainString());
                }
            }
            case OPEN_ANSWER -> {
                cells.put(ItemRowMapper.INSTRUCTIONS, question.payload().path(ItemRowMapper.INSTRUCTIONS).asText(""));
                OpenAnswerColumns.write(question, cells);
            }
            case MATCHING, ORDERING -> listCells(question, format, cells);
            default -> throw ItemExportCompatibility.rejected(question, format, "tipo no admitido por la planilla");
        }
        placeOf(question, cells);
        requireReadable(question, cells, format);
        guardFormulas(cells, format);
        return cells;
    }

    /**
     * Emparejar en {@code matching_pairs} y {@code matching_distractors}, u ordenar en {@code ordering_items}.
     *
     * @param question la pregunta, de emparejar u ordenar
     * @param format   el formato destino
     * @param cells    donde se ponen las celdas
     */
    private static void listCells(final ItemExportQuestion question, final String format, final Map<String, String> cells) {
        if (question.type() == ItemType.ORDERING) {
            cells.put(ItemRowMapper.ORDERING_ITEMS, joined(question, format,
                    MatchingAndOrdering.orderOf(question.criterion())));
            return;
        }
        final List<String> pairs = new ArrayList<>();
        for (final MatchingAndOrdering.Pair pair : MatchingAndOrdering.pairsOf(question.criterion())) {
            if (pair.left().contains(ItemRowMapper.PAIR_SEPARATOR) || pair.right().contains(ItemRowMapper.PAIR_SEPARATOR)) {
                throw ItemExportCompatibility.rejected(question, format, "un elemento contiene la flecha -> de los pares");
            }
            // Junto a la flecha los espacios quedan en el medio del par: joined no los ve y al leer se recortan.
            if (!pair.left().equals(pair.left().strip()) || !pair.right().equals(pair.right().strip())) {
                throw ItemExportCompatibility.rejected(question, format,
                        "un elemento contiene el separador | o espacios de borde");
            }
            pairs.add(pair.left() + " " + ItemRowMapper.PAIR_SEPARATOR + " " + pair.right());
        }
        cells.put(ItemRowMapper.MATCHING_PAIRS, joined(question, format, pairs));
        final List<String> distractors = MatchingAndOrdering.distractorsOf(question.payload(), question.criterion());
        if (!distractors.isEmpty()) {
            cells.put(ItemRowMapper.MATCHING_DISTRACTORS, joined(question, format, distractors));
        }
    }

    /**
     * Los elementos de una lista en una celda; uno con el separador o con espacios de borde no se leeria igual.
     *
     * @param question la pregunta
     * @param format   el formato destino
     * @param elements los elementos
     * @return la celda
     */
    private static String joined(final ItemExportQuestion question, final String format, final List<String> elements) {
        for (final String element : elements) {
            if (element.contains(ItemRowMapper.ANSWER_SEPARATOR) || !element.equals(element.strip())) {
                throw ItemExportCompatibility.rejected(question, format,
                        "un elemento contiene el separador | o espacios de borde");
            }
        }
        return String.join(" " + ItemRowMapper.ANSWER_SEPARATOR + " ", elements);
    }

    private static void placeOf(final ItemExportQuestion question, final Map<String, String> cells) {
        if (question.category() != null) {
            cells.put(ItemRowMapper.CATEGORY, question.category());
        }
        if (question.subcategory() != null) {
            cells.put(ItemRowMapper.SUBCATEGORY, question.subcategory());
        }
    }

    /**
     * BAN-02: en CSV, el texto que una planilla tomaria como formula sale con un apostrofo; XLSX ya escribe texto.
     *
     * @param cells  las celdas ya validadas
     * @param format el formato destino
     */
    private static void guardFormulas(final Map<String, String> cells, final String format) {
        if (CsvItemFileReader.EXTENSION.equals(format)) {
            cells.replaceAll((column, value) -> NUMERIC_COLUMNS.contains(column) ? value : CsvFormulaGuard.guard(value));
        }
    }

    private static void requireReadable(final ItemExportQuestion question, final Map<String, String> cells,
                                        final String format) {
        if (cells.values().stream().anyMatch(value -> !value.equals(value.trim()))) {
            throw ItemExportCompatibility.rejected(question, format, "el lector de planillas recorta espacios de borde");
        }
    }

    private static List<String> headerColumns() {
        final List<String> columns = new ArrayList<>(List.of(ItemRowMapper.TYPE, ItemRowMapper.STATEMENT));
        for (int index = 1; index <= ItemRowMapper.MAX_OPTIONS; index++) {
            columns.add(ItemRowMapper.OPTION_PREFIX + index);
        }
        columns.addAll(List.of(ItemRowMapper.CORRECT_OPTION, ItemRowMapper.CORRECT_VALUE, ItemRowMapper.ACCEPTED_ANSWERS,
                ItemRowMapper.NUMERIC_ANSWER, ItemRowMapper.TOLERANCE, ItemRowMapper.INSTRUCTIONS, ItemRowMapper.MATCHING_PAIRS,
                ItemRowMapper.MATCHING_DISTRACTORS, ItemRowMapper.ORDERING_ITEMS, ItemRowMapper.CATEGORY,
                ItemRowMapper.SUBCATEGORY, OpenAnswerColumns.RUBRIC, OpenAnswerColumns.AI_CORRECTION));
        return List.copyOf(columns);
    }
}
