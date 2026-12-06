package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionResponse;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricCriterionRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricResponse;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import ar.edu.utn.frc.tup.p4.repositories.SavedCriterionRepository;
import ar.edu.utn.frc.tup.p4.repositories.SavedRubricRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.server.ResponseStatusException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.mockito.stubbing.Answer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import ar.edu.utn.frc.tup.p4.entities.SavedRubricEntity;
import ar.edu.utn.frc.tup.p4.entities.SavedCriterionEntity;
import java.util.Optional;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * D24 T-R4 - La biblioteca de criterios y de rubricas contra PostgreSQL de verdad.
 *
 * <p><strong>Necesita Docker.</strong> Prueba lo que H2 no muestra: las dos busquedas con {@code translate} y
 * {@code lower} de PostgreSQL, la version vigente con la subconsulta de {@code max}, y los CHECK y el indice unico de
 * la migracion. Cada test usa un curso nuevo: el usuario de la app no puede borrar filas (HU20).</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SavedLibraryPostgresTest {

    private static final String TEACHER = "teacher-d24-tr4-pg";
    private static final UUID ORG = TestOrganizations.PRIMARY;
    /** Un emoji (U+1F600): 2 unidades UTF-16 y un solo code point. */
    private static final String EMOJI = Character.toString(0x1F600);
    /** Cuantas rubricas guarda cada hilo de la prueba de concurrencia. */
    private static final int CONCURRENT_SAVES = 20;

    /** HU111: la pertenencia al curso la prueba SavedLibraryIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private SavedCriterionService criteria;
    @Autowired
    private SavedRubricService rubrics;
    @Autowired
    private JdbcTemplate jdbc;

    @Autowired private EntityManager entityManager;
    @MockitoSpyBean private SavedCriterionRepository criterionRows;
    @MockitoSpyBean private SavedRubricRepository rubricRows;

    private final UUID course = UUID.randomUUID();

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }


    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("TRX-06 / D24: PUT esperando el lock no crea una version si DELETE confirmo la baja")
    void anUpdateMustRevalidateAConcurrentDeletion(final boolean rubric) throws Exception {
        final UUID id = rubric ? rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, rubric("Inicial", "Concepto")).id()
                : criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER, new SavedCriterionRequest("x", "Inicial", "Texto", null)).id();
        final CountDownLatch locking = new CountDownLatch(1);
        final CountDownLatch deleted = new CountDownLatch(1);
        final AtomicBoolean first = new AtomicBoolean(true);
        final Answer<Object> pause = call -> {
            if (first.compareAndSet(true, false)) {
                locking.countDown();
                assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return rubric ? Optional.ofNullable(entityManager.find(SavedRubricEntity.class, id, LockModeType.PESSIMISTIC_WRITE))
                    : Optional.ofNullable(entityManager.find(SavedCriterionEntity.class, id, LockModeType.PESSIMISTIC_WRITE));
        };
        if (rubric) {
            doAnswer(pause).when(rubricRows).lockForEdit(id);
        } else {
            doAnswer(pause).when(criterionRows).lockForEdit(id);
        }
        try (var executor = Executors.newSingleThreadExecutor()) {
            final Future<?> update = executor.submit(() -> {
                if (rubric) {
                    rubrics.update(LibraryKind.CRITERION, ORG, course, TEACHER, id, rubric("Editada", "Concepto"));
                } else {
                    criteria.update(LibraryKind.CRITERION, ORG, course, TEACHER, id, new SavedCriterionRequest("x", "Editada", "Texto", null));
                }
            });
            try {
                assertThat(locking.await(10, TimeUnit.SECONDS)).isTrue();
                if (rubric) {
                    rubrics.delete(LibraryKind.CRITERION, ORG, course, TEACHER, id);
                } else {
                    criteria.delete(LibraryKind.CRITERION, ORG, course, TEACHER, id);
                }
            } finally {
                deleted.countDown();
            }
            assertThatThrownBy(() -> update.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ResponseStatusException.class);
        } finally {
            reset(criterionRows, rubricRows);
        }
        final String table = rubric ? "saved_rubric_version" : "saved_criterion_version";
        final String column = rubric ? "saved_rubric_id" : "saved_criterion_id";
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos." + table + " WHERE " + column + " = ?",
                Long.class, id)).isOne();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("DOC-02 / D24: dos PUT con la misma version esperada se comparan bajo el lock; solo uno confirma")
    void concurrentExpectedVersionsCannotBothOverwrite(final boolean rubric) throws Exception {
        final UUID id = rubric ? rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, rubric("Inicial", "Concepto")).id()
                : criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER, new SavedCriterionRequest("x", "Inicial", "Texto", null)).id();
        final SavedRubricRequest text = rubric("Editada", "Concepto");
        final SavedRubricRequest rubricUpdate = new SavedRubricRequest(text.name(), text.description(),
                text.generalInstructions(), text.criteria(), 1);
        final CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            final List<Future<Integer>> updates = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                updates.add(executor.submit(() -> {
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        if (rubric) {
                            rubrics.update(LibraryKind.CRITERION, ORG, course, TEACHER, id, rubricUpdate);
                        } else {
                            criteria.update(LibraryKind.CRITERION, ORG, course, TEACHER, id, new SavedCriterionRequest("x", "Editada", "Texto", 1));
                        }
                        return 200;
                    } catch (ResponseStatusException failure) {
                        assertThat(failure).isInstanceOf(FieldRuleViolationException.class);
                        return failure.getStatusCode().value();
                    }
                }));
            }
            start.countDown();
            assertThat(List.of(updates.get(0).get(10, TimeUnit.SECONDS), updates.get(1).get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        assertThat(rubric ? rubrics.get(LibraryKind.CRITERION, ORG, course, TEACHER, id).version() : criteria.get(LibraryKind.CRITERION, ORG, course, TEACHER, id).version())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("D24 T-R4 - el buscador de criterios ignora mayusculas y acentos y muestra la version vigente")
    void theCriteriaSearchWorksOnPostgres() {
        final SavedCriterionResponse definition = criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                new SavedCriterionRequest("concepto", "Definición", "Que es una pila", null));
        criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER, new SavedCriterionRequest("ejemplo", "Ejemplo", "Un caso de USO", null));
        criteria.update(LibraryKind.CRITERION, ORG, course, TEACHER, definition.id(),
                new SavedCriterionRequest("concepto", "Definición", "Que es una pila y su orden LIFO", null));

        final PageResponseDto<SavedCriterionResponse> found = criteria.search(LibraryKind.CRITERION, ORG, course, TEACHER, "DEFINICION", 0, 10);
        assertThat(found.totalElements()).isEqualTo(1);
        assertThat(found.content().getFirst().version()).isEqualTo(2);
        assertThat(criteria.search(LibraryKind.CRITERION, ORG, course, TEACHER, "lifo", 0, 10).totalElements()).isEqualTo(1);
        assertThat(criteria.search(LibraryKind.CRITERION, ORG, course, TEACHER, "uso", 0, 10).content())
                .extracting(SavedCriterionResponse::key).containsExactly("ejemplo");
        final PageResponseDto<SavedCriterionResponse> all = criteria.search(LibraryKind.CRITERION, ORG, course, TEACHER, null, 0, 1);
        assertThat(all.totalElements()).isEqualTo(2);
        assertThat(all.totalPages()).isEqualTo(2);
        assertThat(all.content()).extracting(SavedCriterionResponse::name).containsExactly("Definición");
        // Otro curso no ve nada.
        assertThat(criteria.search(LibraryKind.CRITERION, ORG, UUID.randomUUID(), TEACHER, null, 0, 10).totalElements()).isZero();
    }

    @Test
    @DisplayName("D24 T-R4 - el buscador de rubricas encuentra por el nombre de un criterio, sin acentos")
    void theRubricSearchWorksOnPostgres() {
        final SavedRubricResponse saved = rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, rubric("Rubrica de pilas", "Precisión"));
        rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, rubric("Rubrica de colas", "Claridad"));

        final PageResponseDto<SavedRubricResponse> found = rubrics.search(LibraryKind.CRITERION, ORG, course, TEACHER, "PRECISION", 0, 10);
        assertThat(found.content()).extracting(SavedRubricResponse::name).containsExactly("Rubrica de pilas");
        assertThat(found.content().getFirst().criteria()).hasSize(2);
        assertThat(found.content().getFirst().criteria().getFirst().weight()).isEqualByComparingTo("60");
        assertThat(rubrics.search(LibraryKind.CRITERION, ORG, course, TEACHER, null, 0, 10).content())
                .extracting(SavedRubricResponse::name).containsExactly("Rubrica de colas", "Rubrica de pilas");
        // Cada criterio nuevo de las dos rubricas quedo suelto.
        assertThat(criteria.search(LibraryKind.CRITERION, ORG, course, TEACHER, null, 0, 10).totalElements()).isEqualTo(4);

        final SavedRubricResponse edited = rubrics.update(LibraryKind.CRITERION, ORG, course, TEACHER, saved.id(),
                rubric("Rubrica de pilas v2", "Precisión"));
        assertThat(edited.version()).isEqualTo(2);
        assertThat(rubrics.search(LibraryKind.CRITERION, ORG, course, TEACHER, "v2", 0, 10).totalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("D24 T-R4 - los dos buscadores ordenan por nombre sin acentos: Árbol va antes que zeta")
    void bothSearchesSortIgnoringAccentsOnPostgres() {
        int index = 0;
        for (final String name : List.of("zeta", "Árbol", "nube", "Ñandú", "alfa")) {
            rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, rubric(name, "Precisión"));
            // Cada criterio vivo del curso tiene su clave (H-39): la de todos iguales daria 409.
            criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                    new SavedCriterionRequest("clave_" + index++, name, "Descripcion", null));
        }

        assertThat(rubrics.search(LibraryKind.CRITERION, ORG, course, TEACHER, null, 0, 10).content())
                .extracting(SavedRubricResponse::name).containsExactly("alfa", "Árbol", "Ñandú", "nube", "zeta");
        assertThat(criteria.search(LibraryKind.CRITERION, ORG, course, TEACHER, null, 0, 20).content())
                .extracting(SavedCriterionResponse::name)
                .containsSubsequence("alfa", "Árbol", "Ñandú", "nube", "zeta");
        // La segunda pagina sigue el mismo orden.
        assertThat(rubrics.search(LibraryKind.CRITERION, ORG, course, TEACHER, null, 1, 2).content())
                .extracting(SavedRubricResponse::name).containsExactly("Ñandú", "nube");
    }

    @Test
    @DisplayName("D24 T-R4 - en PostgreSQL el buscador encuentra una rubrica de solo texto por su texto, sin acentos")
    void aTextOnlyRubricIsFoundByItsTextOnPostgres() {
        rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                new SavedRubricRequest("Propia", null, "Evalua la explicación de LIFO", null, null));
        rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, rubric("Otra", "Precisión"));

        final PageResponseDto<SavedRubricResponse> found =
                rubrics.search(LibraryKind.CRITERION, ORG, course, TEACHER, "EXPLICACION DE lifo", 0, 10);
        assertThat(found.content()).extracting(SavedRubricResponse::name).containsExactly("Propia");
        assertThat(found.content().getFirst().criteria()).isEmpty();
    }

    @Test
    @DisplayName("D24 T-R4 - la base rechaza un peso fuera de rango y una version repetida")
    void theMigrationChecksHold() {
        final SavedRubricResponse saved = rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, rubric("Rubrica", "Concepto"));
        final Long version = jdbc.queryForObject(
                "SELECT id FROM teoricos.saved_rubric_version WHERE saved_rubric_id = ?", Long.class, saved.id());
        final Long criterionVersion = jdbc.queryForObject("SELECT id FROM teoricos.saved_criterion_version "
                + "WHERE saved_criterion_id = ?", Long.class, saved.criteria().getFirst().savedCriterionId());

        assertThatThrownBy(() -> jdbc.update("INSERT INTO teoricos.saved_rubric_criterion "
                + "(saved_rubric_version_id, position, saved_criterion_version_id, weight) VALUES (?, 3, ?, 0)",
                version, criterionVersion)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO teoricos.saved_criterion_version "
                + "(saved_criterion_id, version, criterion_key, name, description, author_id, created_at) "
                + "VALUES (?, 1, 'x', 'x', 'x', ?, now())", saved.criteria().getFirst().savedCriterionId(), TEACHER))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("D24 T-R4 - los largos se cuentan en code points: 100 emojis de nombre y 1000 de descripcion entran")
    void theLimitsAreCodePointsOnPostgres() {
        final SavedCriterionResponse saved = criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                new SavedCriterionRequest("concepto", EMOJI.repeat(100), EMOJI.repeat(1000), null));
        assertThat(saved.name()).isEqualTo(EMOJI.repeat(100));
        assertThat(saved.description()).isEqualTo(EMOJI.repeat(1000));

        final SavedRubricResponse rubric = rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                new SavedRubricRequest(EMOJI.repeat(100), EMOJI.repeat(1000), null, List.of(
                        new SavedRubricCriterionRequest(null, null, "todo", "Todo", "Todo", new BigDecimal("100"))), null));
        assertThat(rubric.name()).isEqualTo(EMOJI.repeat(100));
        assertThat(rubric.description()).isEqualTo(EMOJI.repeat(1000));
    }

    @Test
    @DisplayName("H-39 / D24 - dos altas con la misma clave a la vez en el mismo curso: una guarda y la otra es 409")
    void twoCreatesWithTheSameKeyAtOnceLeaveOnlyOne() throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<Object>> attempts = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                final String name = "Nombre " + i;
                attempts.add(executor.submit(() -> {
                    start.await();
                    try {
                        return criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                                new SavedCriterionRequest("repetida", name, "Texto", null)).id();
                    } catch (final ResponseStatusException ex) {
                        return ex.getStatusCode();
                    }
                }));
            }
            start.countDown();
            final List<Object> outcomes = new ArrayList<>();
            for (final Future<Object> attempt : attempts) {
                outcomes.add(attempt.get(10, TimeUnit.SECONDS));
            }
            assertThat(outcomes).filteredOn(UUID.class::isInstance).hasSize(1);
            assertThat(outcomes).filteredOn(HttpStatusCode.class::isInstance).containsExactly(HttpStatus.CONFLICT);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_criterion_version v "
                + "JOIN teoricos.saved_criterion c ON c.id = v.saved_criterion_id "
                + "WHERE c.course_cohort_id = ? AND v.criterion_key = 'repetida'", Long.class, course)).isOne();
    }

    @Test
    @DisplayName("D24 T-R4 - dos rubricas que comparten criterios en orden inverso se guardan a la vez sin deadlock")
    void rubricsSharingCriteriaInOppositeOrderDoNotDeadlock() throws Exception {
        final SavedCriterionResponse concept = criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                new SavedCriterionRequest("concepto", "Concepto", "Explica que es una pila", null));
        final SavedCriterionResponse example = criteria.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                new SavedCriterionRequest("ejemplo", "Ejemplo", "Da un caso", null));
        final SavedRubricRequest forward = shared("Directa", concept, example);
        final SavedRubricRequest backward = shared("Inversa", example, concept);

        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> first = pool.submit(() -> saveTimes(start, forward));
            final Future<?> second = pool.submit(() -> saveTimes(start, backward));
            start.countDown();
            // Sin el bloqueo ordenado, PostgreSQL corta una de las dos con "deadlock detected".
            first.get(1, TimeUnit.MINUTES);
            second.get(1, TimeUnit.MINUTES);
        } finally {
            pool.shutdownNow();
        }
        assertThat(rubrics.search(LibraryKind.CRITERION, ORG, course, TEACHER, null, 0, 1).totalElements())
                .isEqualTo(2L * CONCURRENT_SAVES);
    }

    @Test
    @DisplayName("D24 T-R4 - dos docentes que editan la misma rubrica a la vez crean versiones seguidas, sin choque")
    void twoEditsOfTheSameRubricAtOnceGetConsecutiveVersions() throws Exception {
        final UUID id = rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER,
                new SavedRubricRequest("Compartida", null, "Version inicial", null, null)).id();

        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> first = pool.submit(() -> editTimes(start, id, "Texto del primer docente"));
            final Future<?> second = pool.submit(() -> editTimes(start, id, "Texto del segundo docente"));
            start.countDown();
            // Sin el bloqueo de la cabecera, las dos leerian la misma version vigente y una chocaria con
            // uq_saved_rubric_version.
            first.get(1, TimeUnit.MINUTES);
            second.get(1, TimeUnit.MINUTES);
        } finally {
            pool.shutdownNow();
        }
        final int expected = 1 + 2 * CONCURRENT_SAVES;
        assertThat(rubrics.get(LibraryKind.CRITERION, ORG, course, TEACHER, id).version()).isEqualTo(expected);
        assertThat(jdbc.queryForList("SELECT version FROM teoricos.saved_rubric_version WHERE saved_rubric_id = ? "
                + "ORDER BY version", Integer.class, id))
                .containsExactlyElementsOf(IntStream.rangeClosed(1, expected).boxed().toList());
    }

    private Void editTimes(final CountDownLatch start, final UUID id, final String text) throws InterruptedException {
        start.await();
        for (int i = 0; i < CONCURRENT_SAVES; i++) {
            rubrics.update(LibraryKind.CRITERION, ORG, course, TEACHER, id, new SavedRubricRequest("Compartida", null, text + " " + i, null, null));
        }
        return null;
    }

    private Void saveTimes(final CountDownLatch start, final SavedRubricRequest request) throws InterruptedException {
        start.await();
        for (int i = 0; i < CONCURRENT_SAVES; i++) {
            rubrics.create(LibraryKind.CRITERION, ORG, course, TEACHER, request);
        }
        return null;
    }

    private static SavedRubricRequest shared(final String name, final SavedCriterionResponse first,
                                             final SavedCriterionResponse second) {
        return new SavedRubricRequest(name, null, null, List.of(
                new SavedRubricCriterionRequest(first.id(), first.version(), first.key(), first.name(),
                        first.description(), new BigDecimal("50")),
                new SavedRubricCriterionRequest(second.id(), second.version(), second.key(), second.name(),
                        second.description(), new BigDecimal("50"))), null);
    }

    private static SavedRubricRequest rubric(final String name, final String firstCriterion) {
        return new SavedRubricRequest(name, null, "Corregi con cuidado", List.of(
                new SavedRubricCriterionRequest(null, null, "concepto", firstCriterion, "Explica que es una pila",
                        new BigDecimal("60")),
                new SavedRubricCriterionRequest(null, null, "ejemplo", "Ejemplo", "Da un caso", new BigDecimal("40"))), null);
    }
}
