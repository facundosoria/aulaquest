package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterCatalogQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterExportType;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Applies the type, status and search filters and the order of a catalog
 * query to the resolved catalog, before it is sliced into a page.
 */
final class ParameterCatalogFilter {

    /** Status of a deprecated parameter, the only one INACTIVE keeps. */
    private static final String STATUS_DEPRECATED = "DEPRECATED";

    /** Status filter that keeps only the deprecated parameters. */
    private static final String FILTER_INACTIVE = "INACTIVE";

    /** Sort field that orders by the name shown. */
    private static final String SORT_BY_NAME = "name";

    /** Sort direction that reverses the order. */
    private static final String DESCENDING = "desc";

    /** Language of the names, for an order that ignores case and accents. */
    private static final Locale NAMES_LOCALE = Locale.forLanguageTag("es-AR");

    private ParameterCatalogFilter() {
    }

    /**
     * Keeps the parameters that match the query and orders them.
     *
     * @param catalog every listed parameter, in any order
     * @param query filters and order; a blank value applies none
     * @return the matching parameters in the requested order, never null
     */
    static List<ParameterResponseDto> apply(List<ParameterResponseDto> catalog, ParameterCatalogQueryDto query) {
        Stream<ParameterResponseDto> rows = catalog.stream();
        Optional<ParameterExportType> type = ParameterExportType.parse(query.getType());
        if (type.isPresent()) {
            rows = rows.filter(row -> type.get().includes(row.getParameterType()));
        }
        String status = trimmed(query.getStatus());
        if (!status.isEmpty()) {
            boolean deprecated = FILTER_INACTIVE.equalsIgnoreCase(status);
            rows = rows.filter(row -> STATUS_DEPRECATED.equals(row.getStatus()) == deprecated);
        }
        String search = trimmed(query.getQ()).toLowerCase(Locale.ROOT);
        if (!search.isEmpty()) {
            rows = rows.filter(row -> matches(row, search));
        }
        return rows.sorted(order(query.getSort())).toList();
    }

    /**
     * Name shown for a parameter: its name, or its key when it has none.
     *
     * @param row parameter of the catalog
     * @return the name the screens show
     */
    static String displayName(ParameterResponseDto row) {
        String name = trimmed(row.getName());
        return name.isEmpty() ? row.getKey() : name;
    }

    private static boolean matches(ParameterResponseDto row, String search) {
        return Stream.of(row.getKey(), row.getName(), row.getDescription())
                .anyMatch(text -> text != null && text.toLowerCase(Locale.ROOT).contains(search));
    }

    private static Comparator<ParameterResponseDto> order(String sort) {
        String[] parts = trimmed(sort).toLowerCase(Locale.ROOT).split(",");
        Comparator<ParameterResponseDto> byKey = Comparator.comparing(ParameterResponseDto::getKey);
        Comparator<ParameterResponseDto> comparator = byKey;
        if (SORT_BY_NAME.equals(parts[0])) {
            Collator collator = Collator.getInstance(NAMES_LOCALE);
            collator.setStrength(Collator.PRIMARY);
            comparator = Comparator.comparing(ParameterCatalogFilter::displayName, collator);
        }
        if (parts.length > 1 && DESCENDING.equals(parts[1])) {
            comparator = comparator.reversed();
        }
        // Equal names keep a stable order, whatever the direction.
        return comparator.thenComparing(byKey);
    }

    private static String trimmed(String text) {
        return text == null ? "" : text.trim();
    }
}
