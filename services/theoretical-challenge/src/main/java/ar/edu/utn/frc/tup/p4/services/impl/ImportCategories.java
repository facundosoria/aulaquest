package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.CategoryStatus;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.PreviewCategory;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.CategoryPath;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Ubica cada pregunta de un archivo en la categoria y subcategoria que eligio el profesor en su fila.
 *
 * <p>Las dos son opcionales. Se buscan por nombre en el banco del curso, sin distinguir mayusculas, igual que el
 * indice unico de nombres de BAN-07; la que no existe se crea con {@link ItemCategoryService#create}, asi que valen
 * las mismas reglas que en el alta manual (largo, limite por curso y por categoria, un solo nivel de subcategorias).
 * Una pregunta con subcategoria queda solo en la subcategoria: filtrar por la categoria ya trae las de sus
 * subcategorias.</p>
 *
 * <p>Una categoria que no se puede crear rechaza solo las filas que iban a ella; las demas se importan, como el resto
 * de la importacion. Se crea recien al importar, y solo para las filas que se importan: la previsualizacion no crea
 * nada.</p>
 */
@Component
@RequiredArgsConstructor
public class ImportCategories {

    /** Una subcategoria sin categoria: no hay donde ponerla. */
    static final String CATEGORY_REQUIRED = "item_import.subcategory.category_required";

    /** Un nombre de categoria mas largo que el que admite el banco. */
    static final String CATEGORY_TOO_LONG = "item_import.category.too_long";

    /** Un nombre de subcategoria mas largo que el que admite el banco. */
    static final String SUBCATEGORY_TOO_LONG = "item_import.subcategory.too_long";

    /** Una categoria que el banco no pudo crear por un motivo que no es una regla conocida. */
    static final String CATEGORY_REJECTED = "item_import.category.rejected";

    /** El rechazo del alta cuando el nombre ya existe en el curso, quiza creado en carrera. */
    private static final String NAME_TAKEN = "item.category.name_taken";

    /** Una regla del banco con la forma {@code item.category.limit_reached}. */
    private static final Pattern RULE = Pattern.compile("[a-z_]+(\\.[a-z_]+)+");

    /** Las categorias del curso, para buscarlas por nombre. */
    private final ItemCategoryRepository categories;

    /** El alta de una categoria, con sus reglas y la pertenencia al curso. */
    private final ItemCategoryService categoryService;

    /**
     * Lo que no hace falta ir a la base para saber: subcategoria sin categoria y nombres demasiado largos, en cada una
     * de las categorias de la pregunta.
     *
     * @param entry la pregunta leida, con sus categorias
     * @return los problemas, sin repetir, vacio si las categorias estan bien escritas o no tiene
     */
    static List<RowProblem> problemsOf(final FileEntry entry) {
        final Set<RowProblem> problems = new LinkedHashSet<>();
        for (final CategoryPath path : entry.categories()) {
            if (path.subcategory() != null && path.category() == null) {
                problems.add(new RowProblem(entry.rowNumber(), ItemRowMapper.CATEGORY, CATEGORY_REQUIRED, entry.name()));
            }
            if (path.category() != null && path.category().length() > ItemCategoryEntity.NAME_MAX_LENGTH) {
                problems.add(new RowProblem(entry.rowNumber(), ItemRowMapper.CATEGORY, CATEGORY_TOO_LONG, entry.name()));
            }
            if (path.subcategory() != null && path.subcategory().length() > ItemCategoryEntity.NAME_MAX_LENGTH) {
                problems.add(new RowProblem(entry.rowNumber(), ItemRowMapper.SUBCATEGORY, SUBCATEGORY_TOO_LONG,
                        entry.name()));
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Las categorias vivas del curso, para la previsualizacion: dice cuales ya existen sin crear ninguna.
     *
     * @param organizationId HU112: the caller's organization
     * @param cohortId       el curso del banco
     * @return el banco de categorias del curso
     */
    Book book(final UUID organizationId, final UUID cohortId) {
        return new Book(categories.findAllByOrganizationIdAndCourseCohortIdAndDeletedAtIsNull(organizationId, cohortId));
    }

    /**
     * Busca o crea las categorias de cada pregunta, una vez por nombre aunque las usen muchas filas.
     *
     * @param organizationId HU112: the caller's organization
     * @param authorId       el profesor que importa
     * @param cohortId       el curso del banco
     * @param entries        las preguntas con categoria, ya validadas
     * @return donde va cada pregunta, por fila
     */
    Map<Long, Placement> place(final UUID organizationId, final String authorId, final UUID cohortId,
                               final Collection<FileEntry> entries) {
        final Target target = new Target(organizationId, authorId, cohortId, book(organizationId, cohortId), new HashMap<>());
        final Map<Long, Placement> byRow = new LinkedHashMap<>();
        for (final FileEntry entry : entries) {
            byRow.put(entry.rowNumber(), placeAll(target, entry));
        }
        return byRow;
    }

    /**
     * Todas las categorias de una pregunta; si una no se puede crear, la pregunta no se importa: quedaria en menos
     * lugares que los del archivo. Antes de crear ninguna se revisan todas (los limites del curso y los rechazos ya
     * conocidos), asi una pregunta rechazada no deja creadas las categorias que estaban antes en su lista.
     *
     * @param target el curso y lo que ya se ubico en esta importacion
     * @param entry  la pregunta
     * @return las categorias, sin repetir, o el rechazo de la primera que no se pudo crear
     */
    private Placement placeAll(final Target target, final FileEntry entry) {
        final CategoryLimits limits = new CategoryLimits(target.book());
        for (final CategoryPath path : entry.categories()) {
            final Placement rejected = rejectionOf(target, limits, path);
            if (rejected != null) {
                return rejected;
            }
        }
        // shortcut: las categorias se crean antes que las preguntas, cada una en su transaccion. Un rechazo que no se
        // puede prever deja creadas las que ya se crearon: el de otra categoria de la lista (otra regla del banco, una
        // carrera) o el alta de la pregunta despues (una regla del alta, el curso archivado en el medio). Deshacerlas
        // pediria borrar categorias que otra fila pudo empezar a usar; si molesta, crear categoria y pregunta juntas.
        final Set<Long> ids = new LinkedHashSet<>();
        for (final CategoryPath path : entry.categories()) {
            final Placement placed = placeOne(target, path);
            if (placed.rule() != null) {
                return placed;
            }
            ids.addAll(placed.categoryIds());
        }
        return new Placement(List.copyOf(ids), null, null);
    }

    /**
     * Por que una categoria de la pregunta no se crearia, sin crearla: un rechazo anterior de esta importacion o el
     * limite del curso contando las nuevas de la misma pregunta.
     *
     * @param target el curso y lo que ya se ubico en esta importacion
     * @param limits las nuevas de esta pregunta
     * @param path   la categoria
     * @return el rechazo, o {@code null} si se puede crear
     */
    private static Placement rejectionOf(final Target target, final CategoryLimits limits, final CategoryPath path) {
        final Placement parent = target.placed().get(keyOf(path.category(), null));
        if (parent != null && parent.rule() != null) {
            return parent;
        }
        if (path.subcategory() != null) {
            final Placement child = target.placed().get(keyOf(path.category(), path.subcategory()));
            if (child != null && child.rule() != null) {
                return child;
            }
        }
        final String limit = limits.exceeded(path);
        if (limit == null) {
            return null;
        }
        return new Placement(List.of(), CategoryLimits.fieldOf(limit), limit);
    }

    private Placement placeOne(final Target target, final CategoryPath path) {
        final List<String> parentKey = keyOf(path.category(), null);
        Placement parent = target.placed().get(parentKey);
        if (parent == null) {
            parent = create(target, path.category(), null);
            target.placed().put(parentKey, parent);
        }
        if (path.subcategory() == null || parent.rule() != null) {
            return parent;
        }
        final List<String> childKey = keyOf(path.category(), path.subcategory());
        Placement child = target.placed().get(childKey);
        if (child == null) {
            child = create(target, path.subcategory(), parent.categoryIds().getFirst());
            target.placed().put(childKey, child);
        }
        return child;
    }

    private Placement create(final Target target, final String name, final Long parentId) {
        final Optional<Long> existing = target.book().find(name, parentId);
        if (existing.isPresent()) {
            return Placement.at(existing.get());
        }
        try {
            final Long created = categoryService.create(target.organizationId(), name, target.authorId(),
                    target.cohortId(), parentId).id();
            target.book().add(created, name, parentId);
            return Placement.at(created);
        } catch (TheoryException rejected) {
            if (rejected.getStatusCode().is5xxServerError()) {
                throw rejected;
            }
            final String rule = ruleOf(rejected);
            final Placement refused = new Placement(List.of(), parentId == null ? ItemRowMapper.CATEGORY
                    : ItemRowMapper.SUBCATEGORY, rule);
            if (!NAME_TAKEN.equals(rule)) {
                return refused;
            }
            // Otra importacion o un docente pudo crearla recien: el indice unico la rechaza y se vuelve a buscar.
            final Optional<Long> raced = book(target.organizationId(), target.cohortId()).find(name, parentId);
            raced.ifPresent(id -> target.book().add(id, name, parentId));
            return raced.map(Placement::at).orElse(refused);
        }
    }

    /**
     * La regla de un rechazo del banco ({@code name: item.category.limit_reached} da {@code item.category.limit_reached}).
     *
     * @param rejected el rechazo del alta de la categoria
     * @return la regla, o {@link #CATEGORY_REJECTED} si el motivo no tiene esa forma
     */
    static String ruleOf(final TheoryException rejected) {
        final String reason = Objects.requireNonNullElse(rejected.getReason(), "");
        final String afterField = reason.substring(reason.indexOf(':') + 1);
        final String rule = afterField.split(";", 2)[0].strip();
        return RULE.matcher(rule).matches() ? rule : CATEGORY_REJECTED;
    }

    static String keyOf(final String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * La clave de una categoria o subcategoria de la importacion, en minuscula. Es una lista y no un texto unido con
     * {@code /}: un nombre puede tener {@code /}, y la categoria {@code A/B} chocaria con la subcategoria {@code B} de
     * {@code A}.
     *
     * @param category    la categoria
     * @param subcategory la subcategoria, o {@code null} para la clave de la categoria
     * @return {@code [categoria]} o {@code [categoria, subcategoria]}
     */
    static List<String> keyOf(final String category, final String subcategory) {
        return subcategory == null ? List.of(keyOf(category)) : List.of(keyOf(category), keyOf(subcategory));
    }

    /**
     * Donde va una pregunta: sus categorias o subcategorias, o la regla por la que una no se pudo crear.
     *
     * @param categoryIds las categorias donde queda, vacio si una no se pudo crear
     * @param field       la columna que no se pudo crear, {@code category} o {@code subcategory}, o {@code null}
     * @param rule        la regla del rechazo, o {@code null} si se pudo ubicar
     */
    record Placement(List<Long> categoryIds, String field, String rule) {

        /**
         * Una sola categoria, ya ubicada.
         *
         * @param categoryId la categoria
         * @return la ubicacion
         */
        static Placement at(final Long categoryId) {
            return new Placement(List.of(categoryId), null, null);
        }
    }

    /**
     * El curso donde se importa y lo que ya se ubico en esta importacion, para no buscar ni crear dos veces.
     *
     * @param organizationId HU112: the caller's organization
     * @param authorId       el profesor que importa
     * @param cohortId       el curso del banco
     * @param book           las categorias del curso, con las que se van creando
     * @param placed         lo ya ubicado, por {@link #keyOf(String, String)}
     */
    private record Target(UUID organizationId, String authorId, UUID cohortId, Book book,
                          Map<List<String>, Placement> placed) {
    }

    /** Las categorias vivas de un curso por nombre, sin distinguir mayusculas. */
    static final class Book {

        /** Las categorias por padre ({@code 0} para las de primer nivel) y nombre. */
        private final Map<String, Long> byName = new HashMap<>();

        /** Cuantas categorias vivas hay por padre ({@code 0} para las de primer nivel). */
        private final Map<Long, Integer> byParent = new HashMap<>();

        private Book(final List<ItemCategoryEntity> live) {
            live.forEach(category -> add(category.getId(), category.getName(), category.getParentId()));
        }

        /**
         * Una categoria viva con ese nombre en ese nivel.
         *
         * @param name     el nombre
         * @param parentId la categoria padre, o {@code null} para una de primer nivel
         * @return su id, o vacio si no existe
         */
        Optional<Long> find(final String name, final Long parentId) {
            return Optional.ofNullable(byName.get(keyOf(parentId, name)));
        }

        /**
         * Si la categoria y la subcategoria de una pregunta ya estan en el curso o se crearian al importar.
         *
         * @param path la categoria de la pregunta
         * @return la categoria con el estado de cada nivel, {@code null} el que no trae o el que no se puede crear
         *         (subcategoria sin categoria, nombre demasiado largo): no se crearia al importar
         */
        PreviewCategory preview(final CategoryPath path) {
            final boolean categoryValid = valid(path.category());
            final Optional<Long> categoryId = categoryValid ? find(path.category(), null) : Optional.empty();
            final CategoryStatus categoryStatus = categoryValid ? existence(categoryId) : null;
            final CategoryStatus subcategoryStatus = categoryValid && valid(path.subcategory())
                    ? existence(categoryId.flatMap(parent -> find(path.subcategory(), parent))) : null;
            return new PreviewCategory(path.category(), path.subcategory(), categoryStatus, subcategoryStatus);
        }

        private static boolean valid(final String name) {
            return name != null && name.length() <= ItemCategoryEntity.NAME_MAX_LENGTH;
        }

        private static CategoryStatus existence(final Optional<Long> category) {
            return category.isPresent() ? CategoryStatus.EXISTING : CategoryStatus.NEW;
        }

        private void add(final Long id, final String name, final Long parentId) {
            byName.put(keyOf(parentId, name), id);
            byParent.merge(Objects.requireNonNullElse(parentId, 0L), 1, Integer::sum);
        }

        /**
         * Cuantas categorias vivas hay en un nivel.
         *
         * @param parentId la categoria padre, o {@code null} para las de primer nivel del curso
         * @return cuantas hay
         */
        int children(final Long parentId) {
            return byParent.getOrDefault(Objects.requireNonNullElse(parentId, 0L), 0);
        }

        private static String keyOf(final Long parentId, final String name) {
            return Objects.requireNonNullElse(parentId, 0L) + "/" + ImportCategories.keyOf(name);
        }
    }
}
