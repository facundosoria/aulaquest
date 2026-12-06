package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortStateEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeAppealEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortStateRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #169 (T04 del Backoffice) de punta a punta sobre H2: el pedido HTTP, la autorizacion, el servicio y las
 * consultas reales. Solo Cursos es de mentira ({@link G02Port}); el reloj lo mueve el test.
 *
 * <p>Cada regla de calculo y de acceso del contrato acordado en la issue tiene su test. Las consultas contra
 * PostgreSQL estan en {@code CohortSummaryPostgresTest}.</p>
 */
@SpringBootTest
@Transactional
class CohortSummaryIntegrationTest {

    private static final String API = "/api/theoretical-challenge/courses/";
    private static final Instant NOW = Instant.parse("2026-10-29T15:00:00Z");
    private static final UUID COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e10");
    private static final UUID OTHER_COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e11");
    private static final String TEACHER = "a0000169-0000-4000-8000-000000000001";
    private static final String STUDENT = "a0000169-0000-4000-8000-000000000002";
    private static final String PROFESSOR = "PROFESSOR";
    private static final BigDecimal POINTS = new BigDecimal("100.00");
    private static final BigDecimal GRADE = new BigDecimal("60.00");

    @Autowired private WebApplicationContext context;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private GradeAppealRepository appeals;
    @Autowired private CourseCohortStateRepository cohortStates;
    @Autowired private MovableClock clock;
    @MockitoBean private G02Port courses;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;

    /** Reloj que el test mueve a mano, en microsegundos como el de produccion. */
    static final class MovableClock extends Clock {
        private Instant now = NOW;

        void set(final Instant instant) {
            now = instant.truncatedTo(ChronoUnit.MICROS);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock();
        }
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        clock.set(NOW);
        when(courses.lookup(eq(TestOrganizations.PRIMARY), any(), any())).thenReturn(CohortLookup.missing());
        teaches(TEACHER, COHORT, CohortRole.PROFESSOR);
    }

    // ------------------------------------------------------------ reglas de calculo

    @Test
    @DisplayName("#169: cuenta las pendientes sin vencer, las que vencen en 48 h, la entrega mas vieja y las apelaciones")
    void summarizesTheCohort() throws Exception {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        pending(content, NOW.minus(Duration.ofDays(5)), NOW.plus(Duration.ofHours(24)));
        pending(content, NOW.minus(Duration.ofDays(3)), NOW.plus(Duration.ofHours(72)));
        final ManualCorrectionEntity graded = graded(content);
        appeal(graded);
        final ManualCorrectionEntity resolved = graded(content);
        final GradeAppealEntity upheld = appeal(resolved);
        upheld.uphold(TEACHER, "La nota queda", NOW);
        appeals.saveAndFlush(upheld);

        summary(TEACHER, PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.generated_at").value("2026-10-29T15:00:00Z"))
                .andExpect(jsonPath("$.course_cohort_id").value(COHORT.toString()))
                .andExpect(jsonPath("$.pending_answers.total").value(2))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(1))
                .andExpect(jsonPath("$.pending_answers.oldest_submitted_at").value("2026-10-24T15:00:00Z"))
                .andExpect(jsonPath("$.open_appeals").value(1));
    }

    @Test
    @DisplayName("#169: el total usa el criterio de la cola: sin vencidas (HU82), sin las del plazo HU96 cerrado, sin bajas")
    void theTotalFollowsTheCorrectionQueue() throws Exception {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        pending(content, NOW.minus(Duration.ofDays(2)), NOW.plus(Duration.ofHours(10)));
        pending(content, NOW.minus(Duration.ofDays(9)), NOW.minus(Duration.ofHours(1)));
        final EvaluationEntity closedForTheTeacher = pending(content, NOW.minus(Duration.ofDays(8)),
                NOW.plus(Duration.ofHours(5)));
        closedForTheTeacher.setFinalizeAt(NOW.minus(Duration.ofMinutes(1)));
        evaluations.saveAndFlush(closedForTheTeacher);
        final EvaluationEntity deleted = pending(content, NOW.minus(Duration.ofDays(7)), NOW.plus(Duration.ofHours(5)));
        deleted.markDeleted(NOW);
        evaluations.saveAndFlush(deleted);
        graded(content);

        final long queue = corrections.countPendingInCourse(TestOrganizations.PRIMARY, COHORT, NOW).stream()
                .mapToLong(ManualCorrectionRepository.PendingCount::pending).sum();
        assertThat(queue).as("la cola del curso").isEqualTo(1);
        summary(TEACHER, PROFESSOR)
                .andExpect(jsonPath("$.pending_answers.total").value(queue))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(1))
                .andExpect(jsonPath("$.pending_answers.oldest_submitted_at").value("2026-10-27T15:00:00Z"));
    }

    @Test
    @DisplayName("#169: no suma otra cohorte, la misma cohorte en otra organizacion ni los contenidos sin cohorte")
    void countsOnlyTheCohortOfTheCallerOrganization() throws Exception {
        pending(content(COHORT, TestOrganizations.PRIMARY), NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofHours(1)));
        pending(content(OTHER_COHORT, TestOrganizations.PRIMARY), NOW.minus(Duration.ofDays(1)), null);
        pending(content(COHORT, TestOrganizations.OTHER), NOW.minus(Duration.ofDays(1)), null);
        pending(content(null, TestOrganizations.PRIMARY), NOW.minus(Duration.ofDays(1)), null);
        appeal(graded(content(OTHER_COHORT, TestOrganizations.PRIMARY)));
        appeal(graded(content(COHORT, TestOrganizations.OTHER)));

        summary(TEACHER, PROFESSOR)
                .andExpect(jsonPath("$.pending_answers.total").value(1))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(1))
                .andExpect(jsonPath("$.open_appeals").value(0));
    }

    @Test
    @DisplayName("#169 due_soon: con pendientes y ninguna con plazo es null")
    void withoutDeadlinesDueSoonIsNull() throws Exception {
        pending(content(COHORT, TestOrganizations.PRIMARY), NOW.minus(Duration.ofDays(1)), null);

        final JsonNode pending = body(summary(TEACHER, PROFESSOR)).get("pending_answers");

        assertThat(pending.get("total").asLong()).isEqualTo(1);
        // Presente y en null: jsonPath(...).exists() de Spring no distingue un null de una clave que falta.
        assertThat(pending.has("due_soon")).isTrue();
        assertThat(pending.get("due_soon").isNull()).isTrue();
    }

    @Test
    @DisplayName("#169 due_soon: con plazo y ninguna dentro de las 48 h es 0; justo a las 48 h cuenta")
    void dueSoonIsTheCountInsideTheWindow() throws Exception {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        pending(content, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofHours(49)));

        summary(TEACHER, PROFESSOR).andExpect(jsonPath("$.pending_answers.due_soon").value(0));

        pending(content, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofHours(48)));
        summary(TEACHER, PROFESSOR)
                .andExpect(jsonPath("$.pending_answers.total").value(2))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(1));
    }

    @Test
    @DisplayName("#169 due_soon (PR #194): usa el corte de la cola, finalize_at de la HU96 antes que correction_due_at")
    void dueSoonUsesTheSameCutOffAsTheQueue() throws Exception {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        // finalize_at siempre cae antes que correction_due_at: esta sale de la cola en 24 h aunque la HU82 diga 72.
        final EvaluationEntity withTeacherCutOff = pending(content, NOW.minus(Duration.ofDays(1)),
                NOW.plus(Duration.ofHours(72)));
        withTeacherCutOff.setFinalizeAt(NOW.plus(Duration.ofHours(24)));
        evaluations.saveAndFlush(withTeacherCutOff);
        pending(content, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofHours(72)));

        summary(TEACHER, PROFESSOR)
                .andExpect(jsonPath("$.pending_answers.total").value(2))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(1));
    }

    @Test
    @DisplayName("#169 oldest_submitted_at (PR #194): es la hora de entrega del motor (HU102), no la de proceso")
    void theOldestSubmissionIsTheEngineSubmittedAt() throws Exception {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        // Procesada hace un dia, entregada hace tres: el motor la despacho tarde.
        final EvaluationEntity late = pending(content, NOW.minus(Duration.ofDays(1)), null);
        late.setClosedAt(NOW.minus(Duration.ofDays(3)));
        evaluations.saveAndFlush(late);
        // Sin closed_at queda created_at.
        pending(content, NOW.minus(Duration.ofDays(2)), null);

        summary(TEACHER, PROFESSOR)
                .andExpect(jsonPath("$.pending_answers.oldest_submitted_at").value("2026-10-26T15:00:00Z"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("#169 (PR #194): la llamada a Cursos no retiene una conexion: corre sin transaccion abierta")
    void coursesIsCalledOutsideAnyTransaction() throws Exception {
        final AtomicBoolean inTransaction = new AtomicBoolean(true);
        when(courses.lookup(TestOrganizations.PRIMARY, COHORT, UUID.fromString(TEACHER))).thenAnswer(call -> {
            inTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return CohortLookup.member(new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true));
        });

        summary(TEACHER, PROFESSOR).andExpect(status().isOk());

        assertThat(inTransaction).as("transaccion abierta al llamar a Cursos").isFalse();
    }

    @Test
    @DisplayName("#169: con contenidos y nada pendiente es OK con ceros, no NO_DATA")
    void withTheoryAndNothingPendingItIsOkWithZeros() throws Exception {
        graded(content(COHORT, TestOrganizations.PRIMARY));

        summary(TEACHER, PROFESSOR)
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.pending_answers.total").value(0))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(0))
                .andExpect(jsonPath("$.pending_answers.oldest_submitted_at").value(nullValue()))
                .andExpect(jsonPath("$.open_appeals").value(0));
    }

    @Test
    @DisplayName("#169 NO_DATA: sin contenidos ni entregas los conteos van en null, presentes en el cuerpo")
    void withoutTheoryItIsNoData() throws Exception {
        pending(content(null, TestOrganizations.PRIMARY), NOW.minus(Duration.ofDays(1)), null);

        final JsonNode body = body(summary(TEACHER, PROFESSOR).andExpect(status().isOk()));

        assertThat(body.get("status").asString()).isEqualTo("NO_DATA");
        assertThat(body.get("course_cohort_id").asString()).isEqualTo(COHORT.toString());
        final JsonNode pending = body.get("pending_answers");
        for (final String field : List.of("total", "due_soon", "oldest_submitted_at")) {
            assertThat(pending.has(field)).as(field).isTrue();
            assertThat(pending.get(field).isNull()).as(field).isTrue();
        }
        assertThat(body.has("open_appeals")).isTrue();
        assertThat(body.get("open_appeals").isNull()).isTrue();
    }

    @Test
    @DisplayName("#169 NO_DATA: un contenido dado de baja cuenta solo si todavia tiene entregas vivas")
    void aDeletedContentCountsOnlyWithLiveDeliveries() throws Exception {
        final ContentEntity empty = content(COHORT, TestOrganizations.PRIMARY);
        empty.markDeleted(NOW);
        contents.saveAndFlush(empty);
        summary(TEACHER, PROFESSOR).andExpect(jsonPath("$.status").value("NO_DATA"));

        final ContentEntity replaced = content(COHORT, TestOrganizations.PRIMARY);
        graded(replaced);
        replaced.markDeleted(NOW);
        contents.saveAndFlush(replaced);
        summary(TEACHER, PROFESSOR).andExpect(jsonPath("$.status").value("OK"));
    }

    @Test
    @DisplayName("#169: la respuesta va suelta, en snake_case y sin identidades de alumnos")
    void theBodyIsLooseSnakeCaseAndAnonymous() throws Exception {
        appeal(graded(content(COHORT, TestOrganizations.PRIMARY)));
        pending(content(COHORT, TestOrganizations.PRIMARY), NOW.minus(Duration.ofDays(1)), null);

        final String raw = summary(TEACHER, PROFESSOR).andReturn().getResponse().getContentAsString();
        final JsonNode body = mapper.readTree(raw);

        assertThat(body.propertyNames()).containsExactlyInAnyOrder("status", "generated_at", "course_cohort_id",
                "pending_answers", "open_appeals");
        assertThat(body.get("pending_answers").propertyNames())
                .containsExactlyInAnyOrder("total", "due_soon", "oldest_submitted_at");
        assertThat(raw).doesNotContain(STUDENT);
    }

    // ------------------------------------------------------------ cohorte archivada

    @Test
    @DisplayName("#169: una cohorte archivada responde con las mismas reglas y no es una foto: lo vencido deja de contar")
    void anArchivedCohortKeepsAnsweringAndIsNotASnapshot() throws Exception {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        pending(content, NOW.minus(Duration.ofDays(2)), NOW.plus(Duration.ofHours(12)));
        pending(content, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofHours(60)));
        cohortStates.saveAndFlush(new CourseCohortStateEntity(COHORT, TestOrganizations.PRIMARY, NOW, NOW));

        summary(TEACHER, PROFESSOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.pending_answers.total").value(2))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(1));

        clock.set(NOW.plus(Duration.ofHours(13)));
        summary(TEACHER, PROFESSOR)
                .andExpect(jsonPath("$.pending_answers.total").value(1))
                .andExpect(jsonPath("$.pending_answers.due_soon").value(1))
                .andExpect(jsonPath("$.pending_answers.oldest_submitted_at").value("2026-10-28T15:00:00Z"));
    }

    // ------------------------------------------------------------ acceso

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PROFESSOR_READ_ONLY", "GESTOR"})
    @DisplayName("#169: un PROFESSOR_READ_ONLY o un GESTOR asignado a la cohorte la leen")
    void otherTeachersOfTheCohortReadIt(final String role) throws Exception {
        teaches(TEACHER, COHORT, CohortRole.valueOf(role));

        summary(TEACHER, PROFESSOR).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    @DisplayName("#169: el ADMIN y el GESTOR sin asignacion leen la cohorte de su organizacion")
    void anAdminOrManagerOfTheOrganizationReadsIt(final String role) throws Exception {
        final String caller = "a0000169-0000-4000-8000-000000000010";
        when(courses.lookup(TestOrganizations.PRIMARY, COHORT, UUID.fromString(caller)))
                .thenReturn(CohortLookup.outsider());
        pending(content(COHORT, TestOrganizations.PRIMARY), NOW.minus(Duration.ofDays(1)), null);

        summary(caller, role).andExpect(status().isOk()).andExpect(jsonPath("$.pending_answers.total").value(1));
    }

    @Test
    @DisplayName("#169: un docente de la misma organizacion que no pertenece a la cohorte recibe 403")
    void aTeacherOutsideTheCohortIsForbidden() throws Exception {
        when(courses.lookup(TestOrganizations.PRIMARY, COHORT, UUID.fromString(TEACHER)))
                .thenReturn(CohortLookup.outsider());

        summary(TEACHER, PROFESSOR).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("#169: un alumno no tiene correction.read: 403 antes de llegar a Cursos")
    void aStudentIsForbidden() throws Exception {
        summary(STUDENT, "STUDENT").andExpect(status().isForbidden());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PROFESSOR", "ADMIN", "GESTOR"})
    @DisplayName("#169: una cohorte de otra organizacion responde el mismo cuerpo que una inexistente, a todos los roles")
    void anotherOrganizationLooksLikeAMissingCohort(final String role) throws Exception {
        final UUID foreign = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e12");
        final UUID missing = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e13");
        // Cursos responde 404 a las dos: una cohorte de otra organizacion no existe para quien pregunta (HU112).
        pending(content(foreign, TestOrganizations.OTHER), NOW.minus(Duration.ofDays(1)), null);

        final JsonNode ofAnother = body(summaryOf(foreign, TEACHER, role).andExpect(status().isNotFound()));
        final JsonNode ofNobody = body(summaryOf(missing, TEACHER, role).andExpect(status().isNotFound()));

        for (final String field : List.of("type", "title", "status", "detail", "code", "params", "errors", "message")) {
            assertThat(ofAnother.get(field)).as(field).isEqualTo(ofNobody.get(field));
        }
    }

    @Test
    @DisplayName("#169: si Cursos no responde al validar la cohorte da 503 con Retry-After, tambien al ADMIN")
    void coursesDownIsUnavailable() throws Exception {
        when(courses.lookup(eq(TestOrganizations.PRIMARY), eq(COHORT), any()))
                .thenThrow(new CoursesUnavailableException(Duration.ofSeconds(30), null));

        summary(TEACHER, PROFESSOR).andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));
        summary(TEACHER, "ADMIN").andExpect(status().isServiceUnavailable())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    @DisplayName("#169: un id de cohorte que no es UUID da 400")
    void aMalformedCohortIsABadRequest() throws Exception {
        mvc.perform(as(API + "no-es-un-uuid/summary", TEACHER, PROFESSOR)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("#169 (PR #194): un X-User-Id que no es UUID lo corta el authz-starter con 403, sin llegar a Cursos")
    void aNonUuidCallerIsStoppedBeforeCourses() throws Exception {
        // El starter de Identidad lee X-User-Id como UUID: si no lo es, no hay persona y niega por permiso. El 401
        // de CourseBankGuard queda como defensa si alguien llama al guard por otro camino.
        final JsonNode denial = body(summary("no-es-un-uuid", PROFESSOR).andExpect(status().isForbidden()));
        assertThat(denial.toString()).contains("\"reason\":\"permission\"");
        verify(courses, never()).lookup(any(), any(), any());
    }

    @Test
    @DisplayName("#169: sin identidad del gateway da 401")
    void withoutIdentityItIsUnauthorized() throws Exception {
        mvc.perform(get(API + COHORT + "/summary")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------ ayudas

    private ResultActions summary(final String user, final String role) throws Exception {
        return summaryOf(COHORT, user, role);
    }

    private ResultActions summaryOf(final UUID cohort, final String user, final String role) throws Exception {
        return mvc.perform(as(API + cohort + "/summary", user, role));
    }

    private static MockHttpServletRequestBuilder as(
            final String path, final String user, final String role) {
        return get(path)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user)
                .header(IdentityHeaders.USER_ROLES, role);
    }

    private JsonNode body(final ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void teaches(final String user, final UUID cohort, final CohortRole role) {
        when(courses.lookup(TestOrganizations.PRIMARY, cohort, UUID.fromString(user))).thenReturn(CohortLookup.member(
                new CohortMembership(cohort, role, true, role != CohortRole.PROFESSOR_READ_ONLY)));
    }

    /**
     * Un cuestionario diferido con una pregunta abierta.
     *
     * @param cohort       la cohorte, o null para un contenido sin cohorte
     * @param organization su organizacion
     * @return el contenido guardado
     */
    private ContentEntity content(final UUID cohort, final UUID organization) {
        final ItemEntity open = new ItemEntity(organization, TEACHER, NOW);
        open.addVersion("Explica que es un puerto", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}", NOW);
        final ContentEntity content = new ContentEntity(organization, UUID.randomUUID(), TEACHER, NOW);
        content.setCourseCohortId(cohort);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(POINTS);
        content.addItem(items.saveAndFlush(open).getLatestVersion(), 1, POINTS);
        return contents.saveAndFlush(content);
    }

    /**
     * Una entrega que espera la nota del profesor en la cola.
     *
     * @param content     el contenido
     * @param submittedAt cuando se entrego
     * @param dueAt       el vencimiento de la HU82, o null si no tiene
     * @return la entrega
     */
    private EvaluationEntity pending(final ContentEntity content, final Instant submittedAt, final Instant dueAt) {
        final EvaluationEntity evaluation = delivery(content, submittedAt, dueAt, EvaluationStatus.PENDING);
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                content.getItems().getFirst().getId(), POINTS, null));
        corrections.saveAndFlush(new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(), submittedAt));
        return evaluation;
    }

    /**
     * Una entrega ya corregida, que puede apelarse.
     *
     * @param content el contenido
     * @return su correccion
     */
    private ManualCorrectionEntity graded(final ContentEntity content) {
        final EvaluationEntity evaluation = delivery(content, NOW.minus(Duration.ofDays(4)), null,
                EvaluationStatus.FINAL);
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                content.getItems().getFirst().getId(), POINTS, GRADE));
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(),
                NOW.minus(Duration.ofDays(4)));
        correction.markCorrected(TEACHER, NOW.minus(Duration.ofDays(3)));
        return corrections.saveAndFlush(correction);
    }

    private GradeAppealEntity appeal(final ManualCorrectionEntity correction) {
        return appeals.saveAndFlush(new GradeAppealEntity(UUID.randomUUID(), correction.getId(), STUDENT,
                "Mencione LIFO y el tope, como pide la consigna", GRADE, NOW.minus(Duration.ofDays(1))));
    }

    private EvaluationEntity delivery(final ContentEntity content, final Instant submittedAt, final Instant dueAt,
                                      final String state) {
        final boolean graded = EvaluationStatus.FINAL.equals(state);
        return evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(content.getId()).contentVersion(1).studentId(STUDENT)
                .status(state).correction("DEFERRED").grade(graded ? GRADE : null).createdAt(submittedAt)
                .closedAt(graded ? submittedAt : null).correctionDueAt(dueAt)
                .answersSnapshot("[{\"item_version_id\":" + content.getItems().getFirst().getItemVersion().getId()
                        + ",\"response\":{\"answer\":\"Texto respondido\"}}]").build());
    }
}
