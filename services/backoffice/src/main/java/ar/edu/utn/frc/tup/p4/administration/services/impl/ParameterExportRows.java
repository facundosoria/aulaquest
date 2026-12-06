package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Rows of the parameters export, the same for every file format. They come in
 * the order the catalog screen lists them: by the number inside the key.
 */
final class ParameterExportRows {

    /** Column headers, in the order of the file. */
    static final List<String> HEADERS = List.of(
            "Clave", "Nombre", "Descripción", "Valor", "Versión", "Estado", "Consumidores", "Actualizado");

    /** Zero-based column of the version, stored as a number by a spreadsheet. */
    static final int VERSION_COLUMN = 4;

    /** Zero-based columns a spreadsheet stores as numbers. */
    static final Set<Integer> NUMERIC_COLUMNS = Set.of(VERSION_COLUMN);

    /** Label of a parameter that is in use, whatever its confirmation status. */
    static final String ACTIVE = "Activo";

    /** Label of a deprecated parameter, the "inactive" ones of the screen. */
    static final String INACTIVE = "Inactivo";

    /** Status the registry gives to a parameter that was deleted logically. */
    private static final String DEPRECATED_STATUS = "DEPRECATED";

    /** Separator of the consumers in their cell. */
    private static final String CONSUMERS_SEPARATOR = ", ";

    /** A missing text: an empty cell, never the word null. */
    private static final String EMPTY = "";

    /** Date and time shape of the last update, e.g. 08/10/2026 09:00. */
    private static final DateTimeFormatter UPDATED_AT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /** Everything but the digits of a key. */
    private static final String NOT_DIGITS = "\\D";

    /** Order of the screen: the number in the key, then the key itself. */
    private static final Comparator<ParameterResponseDto> SCREEN_ORDER = Comparator
            .comparing((ParameterResponseDto parameter) -> keyNumber(parameter.getKey()))
            .thenComparing(ParameterResponseDto::getKey, Comparator.nullsFirst(Comparator.naturalOrder()));

    /** Static helpers only: it must not be instantiated. */
    private ParameterExportRows() {
    }

    /**
     * One row per parameter, in the order of the screen.
     *
     * @param parameters parameters of one tab of the catalog
     * @param mapper writes the values that are not plain text
     * @return the rows, empty when there are no parameters
     */
    static List<List<String>> of(final List<ParameterResponseDto> parameters, final ObjectMapper mapper) {
        return of(parameters, value -> valueCell(value, mapper));
    }

    // One row per parameter, in the order of the screen, with the values
    // written by the given function: a printed report words them instead
    // of showing the JSON the registry stores.
    static List<List<String>> of(final List<ParameterResponseDto> parameters,
                                 final Function<Object, String> valueText) {
        return parameters.stream()
                .sorted(SCREEN_ORDER)
                .map(parameter -> row(parameter, valueText))
                .toList();
    }

    private static List<String> row(final ParameterResponseDto parameter, final Function<Object, String> valueText) {
        return List.of(
                text(parameter.getKey()),
                text(parameter.getName()),
                text(parameter.getDescription()),
                parameter.getValue() == null ? EMPTY : valueText.apply(parameter.getValue()),
                parameter.getVersion() == null ? EMPTY : String.valueOf(parameter.getVersion()),
                DEPRECATED_STATUS.equals(parameter.getStatus()) ? INACTIVE : ACTIVE,
                consumers(parameter.getConsumers()),
                updatedAt(parameter.getUpdatedAt()));
    }

    // A text stays as it is; a number, a list or an object is written as the
    // JSON the registry stores, so the file shows the real value.
    private static String valueCell(final Object value, final ObjectMapper mapper) {
        if (value == null) {
            return EMPTY;
        }
        if (value instanceof String text) {
            return text;
        }
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            // Stored values are plain JSON, so this is not expected:
            // the raw text is better than a failed download.
            return String.valueOf(value);
        }
    }

    private static String consumers(final List<String> consumers) {
        return consumers == null ? EMPTY : String.join(CONSUMERS_SEPARATOR, consumers);
    }

    private static String updatedAt(final LocalDateTime updatedAt) {
        return updatedAt == null ? EMPTY : updatedAt.format(UPDATED_AT);
    }

    private static String text(final String value) {
        return value == null ? EMPTY : value;
    }

    // Number inside a key such as PAR-07; a key with no digits sorts first.
    private static BigInteger keyNumber(final String key) {
        final String digits = key == null ? EMPTY : key.replaceAll(NOT_DIGITS, EMPTY);
        return digits.isEmpty() ? BigInteger.ZERO : new BigInteger(digits);
    }
}
