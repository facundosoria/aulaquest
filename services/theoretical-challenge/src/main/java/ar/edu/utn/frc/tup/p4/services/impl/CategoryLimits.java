package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.CategoryPath;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import lombok.RequiredArgsConstructor;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Los limites del alta manual (100 categorias por curso y 20 subcategorias por categoria) contados sobre las
 * categorias nuevas de una importacion, antes de crear ninguna.
 *
 * <p>Lo usan la previsualizacion, para avisar en que filas no entraria la categoria, y la importacion, para rechazar
 * una pregunta sin dejar creadas las categorias anteriores de su lista. Esta separado de {@link ImportCategories}
 * porque no busca ni crea nada: solo cuenta sobre el {@link ImportCategories.Book} del curso.</p>
 */
@RequiredArgsConstructor
final class CategoryLimits {

    /** El limite de categorias del curso, con la regla del alta manual. */
    static final String CATEGORY_LIMIT = "item.category.limit_reached";

    /** El limite de subcategorias de una categoria, con la regla del alta manual. */
    static final String SUBCATEGORY_LIMIT = "item.category.subcategory_limit_reached";

    /** Las categorias vivas del curso. */
    private final ImportCategories.Book book;

    /** Por categoria nueva ({@link ImportCategories#keyOf(String, String)}), si entra en su nivel. */
    private final Map<List<String>, Boolean> counted = new HashMap<>();

    /** Por nivel ({@code ""} el curso, o la categoria padre), cuantas nuevas entraron. */
    private final Map<String, Integer> created = new HashMap<>();

    /**
     * Las preguntas cuya categoria o subcategoria nueva ya no entraria en el banco del curso si se importan todas las
     * que se pueden importar. Asi el profesor se entera antes de importar, y puede elegir menos filas con categorias
     * nuevas.
     *
     * <p>Las categorias nuevas se cuentan en el orden del archivo, que es el orden en que las crearia la importacion:
     * pasan las primeras que entran y el aviso va en las filas de las que no.</p>
     *
     * @param book     las categorias vivas del curso
     * @param creating las preguntas que se crearian, en el orden del archivo
     * @return los avisos por fila; las que no tienen aviso no estan
     */
    static Map<Long, List<RowProblem>> warnings(final ImportCategories.Book book, final List<FileEntry> creating) {
        final CategoryLimits limits = new CategoryLimits(book);
        final Map<Long, List<RowProblem>> warnings = new LinkedHashMap<>();
        for (final FileEntry entry : creating) {
            final List<RowProblem> rowWarnings = limits.warningsOf(entry);
            if (!rowWarnings.isEmpty()) {
                warnings.put(entry.rowNumber(), rowWarnings);
            }
        }
        return warnings;
    }

    private List<RowProblem> warningsOf(final FileEntry entry) {
        final Map<List<String>, Boolean> countedBefore = new HashMap<>(counted);
        final Map<String, Integer> createdBefore = new HashMap<>(created);
        final List<RowProblem> rowWarnings = entry.categories().stream()
                .map(this::exceeded)
                .filter(Objects::nonNull)
                .distinct()
                .map(rule -> new RowProblem(entry.rowNumber(), fieldOf(rule), rule, entry.name()))
                .toList();
        if (!rowWarnings.isEmpty()) {
            // Como al importar: una pregunta que no entra no crea ninguna de sus categorias, asi que no ocupa cupo.
            counted.clear();
            counted.putAll(countedBefore);
            created.clear();
            created.putAll(createdBefore);
        }
        return rowWarnings;
    }

    /**
     * Cuenta una categoria de una pregunta y dice si pasaria un limite.
     *
     * @param path la categoria
     * @return {@link #CATEGORY_LIMIT} o {@link #SUBCATEGORY_LIMIT}, o {@code null} si entra o ya existe
     */
    String exceeded(final CategoryPath path) {
        final Optional<Long> parent = book.find(path.category(), null);
        final String parentKey = ImportCategories.keyOf(path.category());
        if (parent.isEmpty() && !fits(ImportCategories.keyOf(path.category(), null), "", book.children(null),
                ItemCategoryServiceImpl.MAX_CATEGORIES_PER_COURSE)) {
            return CATEGORY_LIMIT;
        }
        if (path.subcategory() == null || parent.flatMap(id -> book.find(path.subcategory(), id)).isPresent()) {
            return null;
        }
        final boolean fit = fits(ImportCategories.keyOf(path.category(), path.subcategory()), parentKey,
                parent.map(book::children).orElse(0), ItemCategoryServiceImpl.MAX_SUBCATEGORIES_PER_CATEGORY);
        return fit ? null : SUBCATEGORY_LIMIT;
    }

    /**
     * La columna de un limite: la categoria para el del curso, la subcategoria para el de una categoria.
     *
     * @param rule {@link #CATEGORY_LIMIT} o {@link #SUBCATEGORY_LIMIT}
     * @return {@code category} o {@code subcategory}
     */
    static String fieldOf(final String rule) {
        return CATEGORY_LIMIT.equals(rule) ? ItemRowMapper.CATEGORY : ItemRowMapper.SUBCATEGORY;
    }

    private boolean fits(final List<String> key, final String level, final int existing, final int max) {
        final Boolean known = counted.get(key);
        if (known != null) {
            return known;
        }
        final int added = created.getOrDefault(level, 0);
        final boolean fit = existing + added < max;
        if (fit) {
            created.put(level, added + 1);
        }
        counted.put(key, fit);
        return fit;
    }
}
