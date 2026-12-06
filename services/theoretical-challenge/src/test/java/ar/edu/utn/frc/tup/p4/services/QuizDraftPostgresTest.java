package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftSummary;
import ar.edu.utn.frc.tup.p4.entities.QuizDraftEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.repositories.QuizDraftRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Borradores del creador de desafios contra PostgreSQL real: el JSONB de ida y vuelta, un borrador por profesor y
 * curso (indice unico del borrador vivo) y las carreras que corta {@code @Version}.
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit lo saltea.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
// Contexto propio contra el contenedor compartido: pool chico y cerrado al terminar, como ItemExportPostgresTest.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class QuizDraftPostgresTest {

    private static final String TEACHER = "teacher-quiz-draft-pg";
    private static final String OTHER_TEACHER = "other-teacher-quiz-draft-pg";
    private static final UUID COURSE = UUID.fromString("3c9d2f1e-6a4b-4c8d-9e0f-1a2b3c4d5e6f");
    private static final UUID OTHER_COURSE = UUID.fromString("7a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");

    @Autowired private QuizDraftService service;
    @Autowired private QuizDraftRepository drafts;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        MigratedPostgres.start();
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

    @AfterEach
    void cleanup() throws SQLException {
        // La app no tiene DELETE (la baja es logica): limpia el duenio de la base.
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.quiz_draft");
        }
    }

    @Test
    @DisplayName("guarda, lee, actualiza y da de baja el borrador con su JSONB intacto; al borrarlo queda libre")
    void roundTrip() {
        final JsonNode first = content("{\"version\":1,\"snapshot\":\"{\\\"a\\\":[1,2]}\"}");

        final QuizDraftSummary created = service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, first);
        assertThat(service.get(TestOrganizations.PRIMARY, TEACHER, COURSE).content()).isEqualTo(first);

        // Un segundo guardado actualiza el mismo borrador: no hay dos para el mismo curso.
        final JsonNode second = content("{\"version\":1,\"snapshot\":\"otro\"}");
        final QuizDraftSummary replaced = service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, second);
        assertThat(replaced.createdAt()).isEqualTo(created.createdAt());
        final QuizDraftResponse read = service.get(TestOrganizations.PRIMARY, TEACHER, COURSE);
        assertThat(read.content()).isEqualTo(second);
        assertThat(read.courseCohortId()).isEqualTo(COURSE);
        assertThat(liveRows(TEACHER)).isEqualTo(1);

        service.delete(TestOrganizations.PRIMARY, TEACHER, COURSE);
        assertNotFound(() -> service.get(TestOrganizations.PRIMARY, TEACHER, COURSE));
        assertNotFound(() -> service.delete(TestOrganizations.PRIMARY, TEACHER, COURSE));

        // Libera el lugar: el proximo borrador de ese curso es uno nuevo.
        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, first);
        assertThat(service.get(TestOrganizations.PRIMARY, TEACHER, COURSE).content()).isEqualTo(first);
        assertThat(liveRows(TEACHER)).isEqualTo(1);
    }

    @Test
    @DisplayName("un profesor tiene un borrador por curso y no se mezclan ni se pisan entre cursos")
    void draftsOfDifferentCoursesDoNotMix() {
        final JsonNode inFirst = content("{\"curso\":\"A\"}");
        final JsonNode inOther = content("{\"curso\":\"B\"}");
        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, inFirst);
        service.save(TestOrganizations.PRIMARY, TEACHER, OTHER_COURSE, inOther);

        assertThat(liveRows(TEACHER)).isEqualTo(2);
        assertThat(service.get(TestOrganizations.PRIMARY, TEACHER, COURSE).content()).isEqualTo(inFirst);
        assertThat(service.get(TestOrganizations.PRIMARY, TEACHER, OTHER_COURSE).content()).isEqualTo(inOther);

        // Borrar el de un curso no toca el del otro: es lo que pasa al crear el desafio de ese curso.
        service.delete(TestOrganizations.PRIMARY, TEACHER, COURSE);
        assertNotFound(() -> service.get(TestOrganizations.PRIMARY, TEACHER, COURSE));
        assertThat(service.get(TestOrganizations.PRIMARY, TEACHER, OTHER_COURSE).content()).isEqualTo(inOther);
    }

    @Test
    @DisplayName("el borrador es por profesor y por organizacion: nadie lee ni pisa el de otro")
    void isolation() {
        final JsonNode mine = content("{\"mio\":true}");
        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, mine);

        assertNotFound(() -> service.get(TestOrganizations.OTHER, TEACHER, COURSE));
        assertNotFound(() -> service.get(TestOrganizations.PRIMARY, OTHER_TEACHER, COURSE));
        assertNotFound(() -> service.delete(TestOrganizations.PRIMARY, OTHER_TEACHER, COURSE));

        // Otro profesor, y el mismo en otra organizacion, tienen su propio borrador para el mismo curso.
        service.save(TestOrganizations.PRIMARY, OTHER_TEACHER, COURSE, content("{\"ajeno\":true}"));
        service.save(TestOrganizations.OTHER, TEACHER, COURSE, content("{\"otra-org\":true}"));

        assertThat(service.get(TestOrganizations.PRIMARY, TEACHER, COURSE).content()).isEqualTo(mine);
    }

    @Test
    @DisplayName("la base no deja dos borradores vivos del mismo profesor y curso: el segundo alta choca")
    void theDatabaseRejectsASecondLiveDraftForTheSameCourse() {
        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, content("{\"uno\":true}"));

        // Lo que pasa si dos primeros guardados leen "no tiene" a la vez: el segundo persist choca.
        final QuizDraftEntity late = new QuizDraftEntity(TestOrganizations.PRIMARY, TEACHER, COURSE,
                "{\"dos\":true}", Instant.now());
        assertThatThrownBy(() -> drafts.saveAndFlush(late)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(service.get(TestOrganizations.PRIMARY, TEACHER, COURSE).content())
                .isEqualTo(content("{\"uno\":true}"));
    }

    @Test
    @DisplayName("un guardado que leyo el borrador antes de la baja choca por version y no lo resucita")
    void aStaleSaveDoesNotResurrectADeletedDraft() {
        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, content("{\"v\":1}"));
        final QuizDraftEntity stale = drafts.findByOrganizationIdAndProfessorIdAndCourseCohortIdAndDeletedAtIsNull(
                TestOrganizations.PRIMARY, TEACHER, COURSE).orElseThrow();

        service.delete(TestOrganizations.PRIMARY, TEACHER, COURSE);
        stale.replaceContent("{\"v\":2}", Instant.now());

        assertThatThrownBy(() -> drafts.saveAndFlush(stale)).isInstanceOf(OptimisticLockingFailureException.class);
        assertNotFound(() -> service.get(TestOrganizations.PRIMARY, TEACHER, COURSE));
    }

    private long liveRows(final String professor) {
        return drafts.findAll().stream().filter(d -> d.getProfessorId().equals(professor) && !d.isDeleted()).count();
    }

    private JsonNode content(final String json) {
        return mapper.readTree(json);
    }

    private static void assertNotFound(final Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
