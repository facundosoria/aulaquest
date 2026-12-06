package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Las dos columnas opcionales de una abierta en la planilla: la rubrica de texto y la marca de correccion con IA
 * (HU123). Las leen {@link ItemRowMapper} al importar y {@link TabularItemExportMapper} al exportar, asi la ida y
 * vuelta por CSV o XLSX no pierde ninguna de las dos.
 */
final class OpenAnswerColumns {

    /** La rubrica de texto de una abierta, opcional: va a {@code criterion.rubric}. */
    static final String RUBRIC = "rubric";

    /** HU123: si una abierta pide la sugerencia de correccion con IA, opcional ({@code true} o {@code false}). */
    static final String AI_CORRECTION = "ai_correction";

    /** Una marca de IA que no es {@code true} ni {@code false}. */
    static final String AI_CORRECTION_INVALID = "item_import.ai_correction.invalid";

    private OpenAnswerColumns() {
    }

    /**
     * Suma la rubrica de la fila al criterio; vacia, la abierta queda sin criterio, como en el alta manual.
     *
     * @param rubric    la celda {@code rubric}, sin espacios de borde
     * @param criterion el criterio que se arma
     */
    static void readRubric(final String rubric, final ObjectNode criterion) {
        if (!rubric.isEmpty()) {
            criterion.put(RUBRIC, rubric);
        }
    }

    /**
     * La marca de IA de la fila; vacia deja el valor por defecto del alta. Solo cambia algo en una abierta: el alta la
     * ignora en los demas tipos.
     *
     * @param rowNumber el numero de fila
     * @param value     la celda {@code ai_correction}, sin espacios de borde
     * @param problems  donde se suma el error si el valor no se entiende
     * @return la marca, si la fila trae una
     */
    static Optional<Boolean> readAiCorrection(final long rowNumber, final String value, final List<RowProblem> problems) {
        final String normalized = value.toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        if ("true".equals(normalized) || "false".equals(normalized)) {
            return Optional.of(Boolean.parseBoolean(normalized));
        }
        problems.add(new RowProblem(rowNumber, AI_CORRECTION, AI_CORRECTION_INVALID));
        return Optional.empty();
    }

    /**
     * Escribe la rubrica de texto, si la hay, y la marca de IA de una abierta exportada.
     *
     * @param question la abierta
     * @param cells    las celdas de la fila
     */
    static void write(final ItemExportQuestion question, final Map<String, String> cells) {
        if (question.criterion().path(RUBRIC).isString()) {
            cells.put(RUBRIC, question.criterion().path(RUBRIC).asText());
        }
        cells.put(AI_CORRECTION, Boolean.toString(question.aiCorrection()));
    }
}
