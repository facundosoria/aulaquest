package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.models.ItemCategoryFilter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryLinkEntity;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryTag;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemBankRow;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategorySummary;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import ar.edu.utn.frc.tup.p4.services.impl.ItemCategoryServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * HU58: la busqueda sin acentos usa {@code translate}, y lo que importa es que PostgreSQL la
 * resuelva igual que H2. Tambien el total de versiones, que sale de la version vigente.
 *
 * <p>HU110: el indice unico parcial por {@code lower(name)} de las categorias y el filtro del banco
 * por categoria. Van en esta clase para reusar su contexto: cada clase con su propio
 * {@code @DynamicPropertySource} abre otro pool contra el mismo contenedor.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
class ItemListingPostgresTest {
    @Test
    @DisplayName("BAN-07 HU110 - en PostgreSQL Sin categoria y las etiquetas usan solo las categorias vivas del curso")
    void uncategorizedAndTagsUseTheCourseCategories() {
        final Instant now = Instant.now();
        final ItemCategoryEntity ofCourse = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, "Del curso BAN07", now));
        final ItemCategoryEntity legacy = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, TEACHER, "Personal BAN07", now));
        final long tagged = saveCourseItem("Con categoria del curso");
        final long legacyOnly = saveCourseItem("Solo con una personal anterior");
        final long untagged = saveCourseItem("Sin categorias");
        links.saveAndFlush(new ItemCategoryLinkEntity(tagged, ofCourse.getId(), now));
        links.saveAndFlush(new ItemCategoryLinkEntity(legacyOnly, legacy.getId(), now));

        // La del curso cuenta igual para todos los docentes; la personal anterior ya no cuenta, ni para su autor.
        for (final String reader : List.of(TEACHER, COLLEAGUE)) {
            assertThat(courseUncategorized(reader)).containsExactlyInAnyOrder(legacyOnly, untagged);
        }
        assertThat(links.findTagsOf(List.of(tagged, legacyOnly)))
                .extracting(ItemCategoryTag::itemId).containsExactly(tagged);

        // Una categoria del curso dada de baja ya no cuenta.
        ofCourse.markDeleted(Instant.now());
        categories.saveAndFlush(ofCourse);
        assertThat(courseUncategorized(COLLEAGUE)).containsExactlyInAnyOrder(tagged, legacyOnly, untagged);
    }

    @Test
    @DisplayName("BAN-07 HU110 - el reemplazo de un colega deja la pregunta con lo pedido: nunca mas de 20 categorias")
    void replacingKeepsTheItemWithinTheLimit() {
        final Instant now = Instant.now();
        final long item = saveCourseItem("Pregunta compartida");
        final ItemCategoryEntity legacy = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, TEACHER, "Personal anterior", now));
        links.saveAndFlush(new ItemCategoryLinkEntity(item, legacy.getId(), now));
        final List<Long> mine = courseCategories("A-", now);
        final List<Long> theirs = courseCategories("B-", now);

        categoryService.assign(TestOrganizations.PRIMARY, item, mine, TEACHER);
        final List<ItemCategorySummary> afterColleague =
                categoryService.assign(TestOrganizations.PRIMARY, item, theirs, COLLEAGUE);

        // Todos ven las mismas 20, y reenviar lo que se ve se acepta.
        assertThat(afterColleague).extracting(ItemCategorySummary::id).containsExactlyInAnyOrderElementsOf(theirs);
        assertThat(categoryService.categoriesOf(List.of(item)).get(item)).hasSize(MAX_PER_ITEM);
        assertThat(categoryService.assign(TestOrganizations.PRIMARY, item,
                afterColleague.stream().map(ItemCategorySummary::id).toList(), TEACHER)).hasSize(MAX_PER_ITEM);
        // La personal anterior, que nadie veia, no queda colgada sumando al limite.
        assertThat(links.findAllByItemId(item)).filteredOn(link -> !link.isDeleted())
                .extracting(ItemCategoryLinkEntity::getCategoryId).containsExactlyInAnyOrderElementsOf(theirs);
    }

    @Test
    @DisplayName("BAN-07 HU110 - el nombre es unico en el curso y aparte entre las personales de cada profesor")
    void courseNamesAreUniquePerCourse() {
        final Instant now = Instant.now();
        categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, "Arboles", now));

        assertThatThrownBy(() -> categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, "ARBOLES", now)))
                .isInstanceOf(DataIntegrityViolationException.class);
        // El mismo nombre entra como personal del mismo profesor y en otro curso.
        assertThat(categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, TEACHER, "arboles", now))
                .getId()).isNotNull();
        assertThat(categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, OTHER_COURSE, TEACHER,
                "Arboles", now)).getId()).isNotNull();
    }

    @Test
    @DisplayName("BAN-07 HU110 - en PostgreSQL una categoria filtra y cuenta tambien sus subcategorias, y borrarla "
            + "las borra")
    void subcategoriesFilterCountAndDeleteWithTheirParent() {
        final long java = categoryService.create(TestOrganizations.PRIMARY, "Java", TEACHER, COURSE, null).id();
        final long theory = categoryService.create(TestOrganizations.PRIMARY, "Teoria", TEACHER, COURSE, java).id();
        final long sql = categoryService.create(TestOrganizations.PRIMARY, "SQL", TEACHER, COURSE, null).id();
        final long sqlTheory = categoryService.create(TestOrganizations.PRIMARY, "Teoria", TEACHER, COURSE, sql).id();
        final long onlyParent = saveCourseItem("Solo en Java");
        final long onlyChild = saveCourseItem("Solo en Java / Teoria");
        final long both = saveCourseItem("En Java y en Java / Teoria");
        final long otherParent = saveCourseItem("En SQL / Teoria");
        categoryService.assign(TestOrganizations.PRIMARY, onlyParent, List.of(java), TEACHER);
        categoryService.assign(TestOrganizations.PRIMARY, onlyChild, List.of(theory), TEACHER);
        categoryService.assign(TestOrganizations.PRIMARY, both, List.of(java, theory), TEACHER);
        categoryService.assign(TestOrganizations.PRIMARY, otherParent, List.of(sqlTheory), TEACHER);

        assertThat(ids(java, false)).containsExactlyInAnyOrder(onlyParent, onlyChild, both);
        assertThat(ids(theory, false)).containsExactlyInAnyOrder(onlyChild, both);
        assertThat(categoryService.list(TestOrganizations.PRIMARY, TEACHER, COURSE))
                .extracting(ItemCategoryResponse::id, ItemCategoryResponse::itemCount, ItemCategoryResponse::parentId)
                .contains(tuple(java, 3L, null), tuple(theory, 2L, java), tuple(sqlTheory, 1L, sql));

        categoryService.delete(TestOrganizations.PRIMARY, java, TEACHER);

        assertThat(categoryService.list(TestOrganizations.PRIMARY, TEACHER, COURSE))
                .extracting(ItemCategoryResponse::id).containsExactlyInAnyOrder(sql, sqlTheory);
        assertThat(ids(null, true)).containsExactlyInAnyOrder(onlyParent, onlyChild, both);
    }

    @Test
    @DisplayName("BAN-07 HU110 - en PostgreSQL el nombre de una subcategoria es unico solo entre sus hermanas")
    void subcategoryNamesAreUniqueAmongSiblings() {
        final Instant now = Instant.now();
        final long java = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, "Java", now)).getId();
        final long sql = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, "SQL", now)).getId();
        assertThat(subcategory(java, "Teoria", now).getId()).isNotNull();

        assertThatThrownBy(() -> subcategory(java, "TEORIA", now)).isInstanceOf(DataIntegrityViolationException.class);
        // El mismo nombre entra bajo otro padre y como categoria de primer nivel.
        assertThat(subcategory(sql, "Teoria", now).getId()).isNotNull();
        assertThat(categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER,
                "Teoria", now)).getId()).isNotNull();
    }

    private ItemCategoryEntity subcategory(final long parentId, final String name, final Instant now) {
        final ItemCategoryEntity child = new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, name, now);
        child.setParentId(parentId);
        return categories.saveAndFlush(child);
    }

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    /** BAN-07: otro curso, para el nombre repetido entre cursos. */
    private static final UUID OTHER_COURSE = UUID.fromString("00000000-0000-0000-0000-000000000112");
    private static final String TEACHER = "teacher-pg";
    /** HU110: en cuantas categorias puede estar una pregunta. */
    private static final int MAX_PER_ITEM = ItemCategoryServiceImpl.MAX_CATEGORIES_PER_ITEM;
    /** BAN-07: otro docente del curso, que no escribio nada. */
    private static final String COLLEAGUE = "colleague-pg";

    @Autowired private ItemRepository items;
    @Autowired private ItemCategoryRepository categories;
    @Autowired private ItemCategoryLinkRepository links;
    @Autowired private ItemCategoryService categoryService;
    /** BAN-07: Cursos deja pasar a los dos docentes; los permisos se prueban en CourseBankIntegrationTest. */
    @MockitoBean private CourseBankGuard courseBankGuard;

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement delLinks = owner.prepareStatement(
                     "DELETE FROM teoricos.item_category_links WHERE category_id IN "
                             + "(SELECT id FROM teoricos.item_categories WHERE author_id = ?)");
             PreparedStatement delCategories = owner.prepareStatement(
                     "DELETE FROM teoricos.item_categories WHERE author_id = ?");
             PreparedStatement delVersions = owner.prepareStatement(
                     "DELETE FROM teoricos.item_versions WHERE item_id IN (SELECT id FROM teoricos.items WHERE author_id = ?)");
             PreparedStatement delItems = owner.prepareStatement(
                     "DELETE FROM teoricos.items WHERE author_id = ?")) {
            delLinks.setString(1, TEACHER);
            delLinks.executeUpdate();
            delCategories.setString(1, TEACHER);
            delCategories.executeUpdate();
            delVersions.setString(1, TEACHER);
            delVersions.executeUpdate();
            delItems.setString(1, TEACHER);
            delItems.executeUpdate();
        }
    }

    @Test
    @DisplayName("PostgreSQL busca sin acentos ni mayusculas y cuenta las versiones de la vigente")
    void searchIgnoresAccentsOnPostgres() {
        final ItemEntity accented = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, Instant.now());
        accented.addVersion("Primera", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
        accented.addVersion("¿Es una OPCIÓN válida?", ItemType.TRUE_FALSE, "{}",
                "{\"correct_value\":true}", Instant.now());
        items.save(accented);
        final ItemEntity other = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, Instant.now());
        other.addVersion("Otra cosa", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
        items.save(other);

        final Page<ItemBankRow> page = items.searchBankSummaries(TestOrganizations.PRIMARY, TEACHER, null, "%opcion valida%",
                ItemCategoryFilter.NONE, null,
                PageRequest.of(0, 10, Sort.unsorted()));

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).totalVersions()).isEqualTo(2);
        assertThat(page.getContent().get(0).statement()).isEqualTo("¿Es una OPCIÓN válida?");
    }

    @Test
    @DisplayName("HU110 Escenario 4 - el indice unico rechaza el mismo nombre en otras mayusculas entre las vivas")
    void uniqueIndexIgnoresCaseAmongLiveCategories() {
        categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, TEACHER, "Signals", Instant.now()));

        assertThatThrownBy(() -> categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, TEACHER, "signals", Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("HU110 - una categoria borrada libera su nombre en el indice")
    void deletedCategoryFreesItsName() {
        final ItemCategoryEntity first = categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, TEACHER, "Signals", Instant.now()));
        first.markDeleted(Instant.now());
        categories.saveAndFlush(first);

        assertThat(categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, TEACHER, "SIGNALS", Instant.now())).getId())
                .isNotNull();
    }

    @Test
    @DisplayName("HU110 CA3/CA5 - en PostgreSQL el filtro por categoria y por Sin categoria, y el borrado sin DELETE")
    void filtersAndDeletionOnPostgres() {
        final long signals = categoryService.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null).id();
        final long inCategory = saveCourseItem("En signals");
        final long uncategorized = saveCourseItem("Sin categoria");
        categoryService.assign(TestOrganizations.PRIMARY, inCategory, List.of(signals), TEACHER);

        assertThat(ids(signals, false)).containsExactly(inCategory);
        assertThat(ids(null, true)).containsExactly(uncategorized);
        assertThat(categoryService.list(TestOrganizations.PRIMARY, TEACHER, COURSE).getFirst().itemCount()).isEqualTo(1);

        // Quitar y volver a poner reactiva la fila: la PK compuesta no choca.
        categoryService.assign(TestOrganizations.PRIMARY, inCategory, List.of(), TEACHER);
        categoryService.assign(TestOrganizations.PRIMARY, inCategory, List.of(signals), TEACHER);
        assertThat(ids(signals, false)).containsExactly(inCategory);

        categoryService.delete(TestOrganizations.PRIMARY, signals, TEACHER);
        assertThat(ids(null, true)).containsExactlyInAnyOrder(inCategory, uncategorized);
    }

    @Test
    @DisplayName("HU110 - dos asignaciones iguales a la vez (doble click) terminan bien y dejan una sola asociacion")
    void concurrentAssignmentsOfTheSameCategoryBothSucceed() throws Exception {
        final long signals = categoryService.create(TestOrganizations.PRIMARY, "Signals", TEACHER, COURSE, null).id();
        final long item = saveCourseItem("Pregunta");
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final List<Future<?>> calls = List.of(
                    pool.submit(() -> assignAfter(start, item, signals)),
                    pool.submit(() -> assignAfter(start, item, signals)));
            start.countDown();
            for (final Future<?> call : calls) {
                call.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(ids(signals, false)).containsExactly(item);
        assertThat(categoryService.list(TestOrganizations.PRIMARY, TEACHER, COURSE).getFirst().itemCount()).isEqualTo(1);
    }

    private void assignAfter(final CountDownLatch start, final long item, final long category) {
        try {
            start.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
        categoryService.assign(TestOrganizations.PRIMARY, item, List.of(category), TEACHER);
    }

    private List<Long> ids(final Long categoryId, final boolean uncategorized) {
        return items.searchBankSummaries(TestOrganizations.PRIMARY, TEACHER, null, null,
                        new ItemCategoryFilter(categoryId, uncategorized, null), null,
                        PageRequest.of(0, 10, Sort.unsorted()))
                .map(ItemBankRow::itemId).getContent();
    }

    private List<Long> courseCategories(final String prefix, final Instant now) {
        return IntStream.range(0, MAX_PER_ITEM)
                .mapToObj(i -> categories.saveAndFlush(
                        new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, prefix + i, now)).getId())
                .toList();
    }

    private List<Long> courseUncategorized(final String reader) {
        return items.searchBankSummaries(TestOrganizations.PRIMARY, reader, null, null,
                        new ItemCategoryFilter(null, true, COURSE), COURSE, PageRequest.of(0, 10, Sort.unsorted()))
                .map(ItemBankRow::itemId).getContent();
    }

    private long saveCourseItem(final String statement) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, Instant.now());
        item.setCourseCohortId(COURSE);
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
        return items.saveAndFlush(item).getId();
    }
}
