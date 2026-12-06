package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealDecision;
import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.PendingAppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.ResolveAppealRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionSuggestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CriterionScoreResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU122 contra el esquema real migrado por Flyway en PostgreSQL: el alumno apela una pregunta abierta ya
 * corregida, el docente la ve sin saber de quien es y la resuelve, y una nota modificada pasa por la
 * recorreccion (HU34) y la rectificacion (HU54). El indice unico y el bloqueo se prueban con pedidos a la vez.
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GradeAppealPostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");
    private static final String TEACHER = "a0000122-0000-4000-8000-000000000001";
    private static final String OTHER_TEACHER = "a0000122-0000-4000-8000-000000000002";
    private static final String STUDENT = "a0000122-0000-4000-8000-000000000003";
    private static final String OTHER_STUDENT = "a0000122-0000-4000-8000-000000000004";
    private static final String REASON = "Mencione LIFO y el tope, como pide la consigna";
    private static final String RESPONSE = "Revise la respuesta: el tope esta bien explicado";
    private static final String RECTIFIED = "CHALLENGE_GRADE_RECTIFIED";
    private static final int THREADS = 2;
    private static final int TIMEOUT_SECONDS = 30;

    @Autowired private EvaluationService closure;
    @Autowired private ManualCorrectionService queue;
    @Autowired private GradeAppealService appeals;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WebApplicationContext context;
    @MockitoBean private G02Port courses;
    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.context).apply(springSecurity()).build();
    }

    /** El Tema 07 de mentira: el cierre marca las abiertas para pedir sugerencia y nada sale a la red. */
    @TestConfiguration
    static class FakeLlm {
        @Bean
        @Primary
        LlmCorrectionPortStub llmCorrectionPortStub() {
            return new LlmCorrectionPortStub();
        }
    }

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
    void cleanup() throws Exception {
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("UPDATE teoricos.items SET source_item_version_id = NULL, source_item_id = NULL");
            for (final String table : List.of("grade_appeal", "correction_history", "manual_correction", "outbox_event",
                    "grade_rectification", "evaluation_revision", "recalculation", "evaluation_item", "evaluation",
                    "draft_attempt", "content_items", "contents", "item_audit", "item_versions", "items")) {
                statement.execute("DELETE FROM teoricos." + table);
            }
        }
    }

    @Test
    @DisplayName("HU122 escenario 1 / CA1: con la nota publicada hace 3 dias, el alumno apela y queda PENDING")
    void aStudentAppealsAGradedOpenQuestion() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        correctedDaysAgo(graded, 3);

        final AppealResponse appeal = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON);

        assertThat(appeal.status()).isEqualTo(AppealStatus.PENDING);
        assertThat(appeal.itemVersionId()).isEqualTo(graded.openVersionId());
        assertThat(appeal.previousPoints()).isEqualByComparingTo("20.00");
        assertThat(appeal.teacherResponse()).isNull();
        assertThat(appeals.mine(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId())).singleElement()
                .satisfies(mine -> assertThat(mine.appealId()).isEqualTo(appeal.appealId()));
    }

    @Test
    @DisplayName("HU112 CA2/CA3: otra organizacion no apela, no ve, no lista ni resuelve apelaciones de la organizacion primaria")
    void appealsOfTupAreInvisibleToAnotherOrganization() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        correctedDaysAgo(graded, 3);

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.OTHER, STUDENT, graded.deliveryId(),
                graded.openVersionId(), REASON)).isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(appealCount()).as("el 404 de otra organizacion no guarda nada").isZero();

        final AppealResponse appeal = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(),
                graded.openVersionId(), REASON);
        assertThat(appeals.mine(TestOrganizations.OTHER, STUDENT, graded.deliveryId())).isEmpty();
        assertThat(appeals.pending(TestOrganizations.OTHER, TEACHER, null, null)).isEmpty();
        assertThat(appeals.pendingCount(TestOrganizations.OTHER, TEACHER, null, null, null).pending()).isZero();
        assertThat(appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, null)).hasSize(1);
        assertThatThrownBy(() -> appeals.resolve(TestOrganizations.OTHER, TEACHER, appeal.appealId(),
                new ResolveAppealRequest(AppealDecision.UPHELD, null, RESPONSE)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(appeals.mine(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId())).singleElement()
                .satisfies(mine -> assertThat(mine.status()).isEqualTo(AppealStatus.PENDING));
    }

    @Test
    @DisplayName("HU122 escenario 2 / CA2: con la nota publicada hace 8 dias, apelar da 422 y no se guarda nada")
    void anAppealAfterTheWindowIsRejected() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        correctedDaysAgo(graded, 8);

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_APPEAL_DEADLINE_PASSED);
                });
        assertThat(appealCount()).isZero();
    }

    @Test
    @DisplayName("HU122 escenario 3 / CA3: una segunda apelacion de la misma pregunta da 409")
    void aSecondAppealIsAConflict() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON);

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), "otra vez"))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_APPEAL_ALREADY_EXISTS));
        assertThat(appealCount()).isOne();
    }

    @Test
    @DisplayName("HU122-CA3: dos apelaciones a la vez de la misma pregunta dejan una sola, por el indice unico")
    void twoSimultaneousAppealsLeaveOne() throws Exception {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));

        final List<Object> outcomes = race(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(),
                graded.openVersionId(), REASON));

        assertThat(appealCount()).isOne();
        assertThat(outcomes).filteredOn(AppealResponse.class::isInstance).hasSize(1);
        assertThat(outcomes).filteredOn(TheoryException.class::isInstance).singleElement()
                .satisfies(ex -> assertThat(((TheoryException) ex).code())
                        .isEqualTo(TheoryErrorCode.THEORY_APPEAL_ALREADY_EXISTS));
    }

    @Test
    @DisplayName("HU122-CA1: una pregunta que todavia espera al profesor no se puede apelar (409)")
    void anUngradedQuestionCannotBeAppealed() {
        final Seeded seeded = seed();
        closeDelivery(seeded);

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, seeded.deliveryId(), seeded.openVersionId(), REASON))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_APPEAL_NOT_GRADED));
    }

    @Test
    @DisplayName("HU122-CA1: una pregunta de correccion automatica no se puede apelar (404)")
    void anObjectiveQuestionCannotBeAppealed() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.objectiveVersionId(), REASON))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("HU122-CA9: otro alumno no puede apelar ni ver las apelaciones de un intento ajeno")
    void anotherStudentCannotAppealNorSee() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON);

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, OTHER_STUDENT, graded.deliveryId(), graded.openVersionId(), REASON))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> appeals.mine(TestOrganizations.PRIMARY, OTHER_STUDENT, graded.deliveryId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @DisplayName("HU122-CA5 / HU56: el docente ve la apelacion con la respuesta y el motivo, sin el alumno")
    void theTeacherSeesThePendingAppealAnonymously() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON);

        final List<PendingAppealResponse> pending = appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, null);

        assertThat(pending).singleElement().satisfies(row -> {
            assertThat(row.reason()).isEqualTo(REASON);
            assertThat(row.answer()).isEqualTo("Una estructura LIFO");
            assertThat(row.points()).isEqualByComparingTo("60.00");
            assertThat(row.previousPoints()).isEqualByComparingTo("20.00");
            assertThat(row.instructions()).isEqualTo("Maximo 5 lineas");
        });
        assertThat(pending.toString()).doesNotContain(STUDENT).doesNotContain(graded.deliveryId().toString());
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null).pending()).isOne();
        assertThat(appeals.pending(TestOrganizations.PRIMARY, OTHER_TEACHER, null, null)).isEmpty();
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, OTHER_TEACHER, null, null, null).pending()).isZero();
    }

    @Test
    @DisplayName("D24 T-R3 / review PR #165 M1: la bandeja de apelaciones muestra el desglose por criterio al docente")
    void theAppealTrayShowsTheBreakdownByCriterion() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        // La abierta del escenario no corrige con IA: la sugerencia se deja como la guarda SuggestionDetailWriter.
        jdbc.update("UPDATE teoricos.manual_correction SET suggestion_status = 'SUGGESTED', suggestion_requested_at = now(), "
                + "suggestion_correct = false, suggestion_reason = 'RUBRIC_NOT_MET', suggestion_source = ?, "
                + "suggestion_suspect = false, suggested_at = now(), suggestion_detail = CAST(? AS jsonb) "
                + "WHERE evaluation_item_id = ?", ManualCorrectionEntity.SUGGESTION_SOURCE_LLM,
                "{\"ai_outcome\":\"APPLIED\",\"score\":0.5,\"criteria_scores\":[{\"key\":\"concepto\","
                        + "\"name\":\"Concepto\",\"weight\":60,\"score\":0.5,\"justification\":\"Explica a medias\"}]}",
                graded.evaluationItemId());
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON);

        final CorrectionSuggestionResponse suggestion = appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, null)
                .getFirst().suggestion();

        assertThat(suggestion.criteriaScores()).extracting(CriterionScoreResponse::key).containsExactly("concepto");
        assertThat(suggestion.criteriaScores().getFirst().justification()).isEqualTo("Explica a medias");
    }

    @Test
    @DisplayName("HU122: con content_id cuenta solo ese cuestionario; sin content_id cuenta todo; una apelacion resuelta no cuenta")
    void countPendingAppealsByContentAndResolvedDoesNotCount() {
        final Seeded seeded1 = seed(TEACHER, STUDENT);
        final Graded graded1 = gradedDelivery(seeded1, new BigDecimal("20.00"));
        final UUID appeal1Id = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded1.deliveryId(), graded1.openVersionId(), REASON).appealId();

        final Seeded seeded2 = seed(TEACHER, OTHER_STUDENT);
        final Graded graded2 = gradedDelivery(seeded2, new BigDecimal("30.00"));
        appeals.appeal(TestOrganizations.PRIMARY, OTHER_STUDENT, graded2.deliveryId(), graded2.openVersionId(), "Otro motivo");

        // Con content_id de cuestionario 1: solo 1
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, seeded1.contentId(), null, null).pending()).isEqualTo(1);
        // Con content_id de cuestionario 2: solo 1
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, seeded2.contentId(), null, null).pending()).isEqualTo(1);
        // Sin content_id: cuenta ambas
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null).pending()).isEqualTo(2);
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null).pending()).isEqualTo(2);

        // Contenido inexistente => 0
        final UUID nonExistentContent = UUID.randomUUID();
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, nonExistentContent, null, null).pending()).isZero();

        // Cuestionario de otro profesor
        final Seeded seededOther = seed(OTHER_TEACHER, "student-otro-docente");
        final Graded gradedOther = gradedDelivery(OTHER_TEACHER, seededOther, new BigDecimal("25.00"));
        appeals.appeal(TestOrganizations.PRIMARY, "student-otro-docente", gradedOther.deliveryId(), gradedOther.openVersionId(), "Motivo ajeno");

        // El profesor consulta el contenido ajeno => 0 (nunca 404, D8)
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, seededOther.contentId(), null, null).pending()).isZero();

        // Se resuelve la apelacion del cuestionario 1 (UPHELD): ya no cuenta como pendiente
        appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appeal1Id, new ResolveAppealRequest(AppealDecision.UPHELD, null, RESPONSE));

        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, seeded1.contentId(), null, null).pending()).isZero();
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, seeded2.contentId(), null, null).pending()).isEqualTo(1);
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null).pending()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU122: con challengeId cuenta las apelaciones de todas las versiones del desafio, no las de otro")
    void countPendingAppealsOfEveryVersionOfAChallenge() {
        final UUID challengeId = UUID.randomUUID();
        final Seeded version1 = seed(TEACHER, STUDENT);
        final Seeded version2 = seed(TEACHER, OTHER_STUDENT);
        final Seeded otherChallenge = seed(TEACHER, "student-otro-desafio");
        jdbc.update("UPDATE teoricos.contents SET challenge_id = ? WHERE id IN (?, ?)",
                challengeId, version1.contentId(), version2.contentId());
        final Graded graded1 = gradedDelivery(version1, new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded1.deliveryId(), graded1.openVersionId(), REASON);
        final Graded graded2 = gradedDelivery(version2, new BigDecimal("30.00"));
        appeals.appeal(TestOrganizations.PRIMARY, OTHER_STUDENT, graded2.deliveryId(), graded2.openVersionId(), REASON);
        final Graded gradedOther = gradedDelivery(otherChallenge, new BigDecimal("25.00"));
        appeals.appeal(TestOrganizations.PRIMARY, "student-otro-desafio", gradedOther.deliveryId(),
                gradedOther.openVersionId(), REASON);

        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, challengeId).pending())
                .isEqualTo(2);
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, OTHER_TEACHER, null, null, challengeId).pending())
                .isZero();
        // Sin curso, el listado se acota igual: las dos versiones, no el otro desafio
        assertThat(appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, challengeId))
                .extracting(PendingAppealResponse::contentId)
                .containsExactlyInAnyOrder(version1.contentId(), version2.contentId());
    }

    @Test
    @DisplayName("HU122: en un curso, challenge_id cuenta y lista las apelaciones de todas las versiones del desafio")
    void countAndListPendingAppealsOfEveryVersionOfAChallengeInACourse() {
        final UUID challengeId = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID reader = UUID.randomUUID();
        when(courses.membershipOf(TestOrganizations.PRIMARY, course, reader))
                .thenReturn(Optional.of(new CohortMembership(course, CohortRole.PROFESSOR, true, true)));
        final Seeded version1 = seed(TEACHER, STUDENT);
        final Seeded version2 = seed(TEACHER, OTHER_STUDENT);
        final Seeded otherChallenge = seed(TEACHER, "student-otro-desafio");
        jdbc.update("UPDATE teoricos.contents SET challenge_id = ? WHERE id IN (?, ?)",
                challengeId, version1.contentId(), version2.contentId());
        final Graded graded1 = gradedDelivery(version1, new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded1.deliveryId(), graded1.openVersionId(), REASON);
        final Graded graded2 = gradedDelivery(version2, new BigDecimal("30.00"));
        appeals.appeal(TestOrganizations.PRIMARY, OTHER_STUDENT, graded2.deliveryId(), graded2.openVersionId(), REASON);
        final Graded gradedOther = gradedDelivery(otherChallenge, new BigDecimal("25.00"));
        appeals.appeal(TestOrganizations.PRIMARY, "student-otro-desafio", gradedOther.deliveryId(),
                gradedOther.openVersionId(), REASON);
        // El curso se asigna al final: corregir y apelar lo hace el autor, que no es docente del curso.
        jdbc.update("UPDATE teoricos.contents SET course_cohort_id = ? WHERE id IN (?, ?, ?)", course,
                version1.contentId(), version2.contentId(), otherChallenge.contentId());
        final String teacher = reader.toString();

        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, teacher, null, course, challengeId).pending())
                .isEqualTo(2);
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, teacher, null, course, null).pending())
                .isEqualTo(3);
        assertThat(appeals.pending(TestOrganizations.PRIMARY, teacher, course, challengeId))
                .extracting(PendingAppealResponse::contentId)
                .containsExactlyInAnyOrder(version1.contentId(), version2.contentId());
        assertThat(appeals.pending(TestOrganizations.PRIMARY, teacher, course, null)).hasSize(3);
    }

    @Test
    @DisplayName("HU122: GET /corrections/appeals/count HTTP acota por content_id, valida 400 y autoriza (STUDENT 403, MS 403, anonimo 401)")
    void countHttpEndpointOnPostgres() throws Exception {
        final Seeded seeded1 = seed(TEACHER, STUDENT);
        final Graded graded1 = gradedDelivery(seeded1, new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded1.deliveryId(), graded1.openVersionId(), REASON);

        final Seeded seeded2 = seed(TEACHER, OTHER_STUDENT);
        final Graded graded2 = gradedDelivery(seeded2, new BigDecimal("30.00"));
        appeals.appeal(TestOrganizations.PRIMARY, OTHER_STUDENT, graded2.deliveryId(), graded2.openVersionId(), "Otro motivo");

        final String countUrl = "/api/theoretical-challenge/corrections/appeals/count";

        // Con content_id acota a 1
        mockMvc.perform(asUser(get(countUrl).queryParam("content_id", seeded1.contentId().toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(1));

        // Sin content_id devuelve 2
        mockMvc.perform(asUser(get(countUrl), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(2));

        // Contenido inexistente => {"pending": 0} (nunca 404, D8)
        mockMvc.perform(asUser(get(countUrl).queryParam("content_id", UUID.randomUUID().toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(0));

        // content_id invalido => 400
        mockMvc.perform(asUser(get(countUrl).queryParam("content_id", "invalido"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());

        // STUDENT => 403
        mockMvc.perform(asUser(get(countUrl), STUDENT, "STUDENT"))
                .andExpect(status().isForbidden());

        // MS (servicio sin rol usuario) => 403
        mockMvc.perform(get(countUrl)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "microservice-1"))
                .andExpect(status().isForbidden());

        // Sin identidad => 401
        mockMvc.perform(get(countUrl))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("HU122 escenario 4 / CA6: mantener la nota la deja UPHELD, con respuesta y sin emitir nada")
    void upholdingKeepsTheGrade() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON).appealId();

        appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId, new ResolveAppealRequest(AppealDecision.UPHELD, null, RESPONSE));

        assertThat(appeals.mine(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId())).singleElement().satisfies(appeal -> {
            assertThat(appeal.status()).isEqualTo(AppealStatus.UPHELD);
            assertThat(appeal.teacherResponse()).isEqualTo(RESPONSE);
            assertThat(appeal.newPoints()).isNull();
            assertThat(appeal.resolvedAt()).isNotNull();
        });
        assertThat(openPoints(graded)).isEqualByComparingTo("20.00");
        assertThat(rectifiedEvents()).isZero();
        assertThat(appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, null)).isEmpty();
    }

    @Test
    @DisplayName("HU122 escenario 5 / CA7: modificar a 50 cambia la nota y escribe la rectificacion en el outbox")
    void modifyingRectifiesTheGrade() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON).appealId();

        appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.MODIFIED, new BigDecimal("50.00"), RESPONSE));

        assertThat(appeals.mine(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId())).singleElement().satisfies(appeal -> {
            assertThat(appeal.status()).isEqualTo(AppealStatus.MODIFIED);
            assertThat(appeal.previousPoints()).isEqualByComparingTo("20.00");
            assertThat(appeal.newPoints()).isEqualByComparingTo("50.00");
        });
        assertThat(openPoints(graded)).isEqualByComparingTo("50.00");
        assertThat(rectifiedEvents()).isOne();
        assertThat(jdbc.queryForObject("SELECT reason FROM teoricos.correction_history "
                + "WHERE new_points = 50.00", String.class)).isEqualTo(RESPONSE);
    }

    @Test
    @DisplayName("HU122-CA6: MODIFIED sin puntaje, UPHELD con puntaje o el mismo puntaje dan 400")
    void inconsistentResolutionsAreRejected() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON).appealId();

        assertBadRequest(() -> appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.MODIFIED, null, RESPONSE)), "appeal.points.required");
        assertBadRequest(() -> appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.UPHELD, BigDecimal.TEN, RESPONSE)), "appeal.points.not_allowed");
        assertBadRequest(() -> appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.MODIFIED, new BigDecimal("20.00"), RESPONSE)),
                "appeal.points.unchanged");
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null).pending()).isOne();
    }

    @Test
    @DisplayName("HU122-CA8: una apelacion resuelta no se vuelve a resolver (409)")
    void aResolvedAppealCannotBeResolvedAgain() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON).appealId();
        appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId, new ResolveAppealRequest(AppealDecision.UPHELD, null, RESPONSE));

        assertThatThrownBy(() -> appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.MODIFIED, new BigDecimal("50.00"), RESPONSE)))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_APPEAL_ALREADY_RESOLVED));
        assertThat(openPoints(graded)).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("A7: en un curso, el ajeno recibe 404 y el gestor, que lee pero no corrige, 403")
    void inACourseAnOutsiderGetsNotFoundAndAGestorForbidden() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID course = UUID.randomUUID();
        jdbc.update("UPDATE teoricos.contents SET course_cohort_id = ? WHERE id = ?", course, graded.contentId());
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(),
                graded.openVersionId(), REASON).appealId();
        final UUID gestor = UUID.randomUUID();
        final ResolveAppealRequest uphold = new ResolveAppealRequest(AppealDecision.UPHELD, null, RESPONSE);

        assertThatThrownBy(() -> appeals.resolve(TestOrganizations.PRIMARY, gestor.toString(), appealId, uphold))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        when(courses.membershipOf(TestOrganizations.PRIMARY, course, gestor))
                .thenReturn(Optional.of(new CohortMembership(course, CohortRole.GESTOR, true, true)));
        assertThatThrownBy(() -> appeals.resolve(TestOrganizations.PRIMARY, gestor.toString(), appealId, uphold))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("HU122-CA9: un docente ajeno recibe 404 al resolver y la apelacion sigue pendiente")
    void anotherTeacherCannotResolve() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON).appealId();

        assertThatThrownBy(() -> appeals.resolve(TestOrganizations.PRIMARY, OTHER_TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.UPHELD, null, RESPONSE)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null).pending()).isOne();
    }

    @Test
    @DisplayName("HU122 escenario 6: dos resoluciones a la vez aplican una sola; la otra ve la apelacion resuelta")
    void twoSimultaneousResolutionsApplyOne() throws Exception {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON).appealId();

        final List<Object> outcomes = race(() -> appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.MODIFIED, new BigDecimal("50.00"), RESPONSE)));

        assertThat(outcomes).filteredOn(TheoryException.class::isInstance).singleElement()
                .satisfies(ex -> assertThat(((TheoryException) ex).code())
                        .isEqualTo(TheoryErrorCode.THEORY_APPEAL_ALREADY_RESOLVED));
        assertThat(rectifiedEvents()).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.correction_history WHERE new_points = 50.00",
                Long.class)).isOne();
    }

    @Test
    @DisplayName("HU122: PostgreSQL rechaza una apelacion resuelta sin respuesta y un motivo de mas de 1000 caracteres")
    void theDatabaseGuardsTheAppealShape() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON);

        assertThatThrownBy(() -> jdbc.update("UPDATE teoricos.grade_appeal SET status = 'UPHELD'"))
                .hasMessageContaining("ck_grade_appeal_resolution");
        assertThatThrownBy(() -> jdbc.update("UPDATE teoricos.grade_appeal SET reason = repeat('a', 1001)"))
                .hasMessageContaining("ck_grade_appeal_reason");
    }

    @Test
    @DisplayName("HU122-CA6: una respuesta de 4 caracteres rodeada de espacios da 400 y la apelacion sigue pendiente")
    void aPaddedShortResponseIsRejected() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final UUID appealId = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON).appealId();

        assertBadRequest(() -> appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appealId,
                new ResolveAppealRequest(AppealDecision.UPHELD, null, "    abcd    ")),
                "appeal.teacher_response.too_short");
        assertThat(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null).pending()).isOne();
    }

    @Test
    @DisplayName("HU122-CA2: sin fecha de correccion el plazo se trata como vencido, nunca como abierto")
    void aGradeWithoutCorrectionDateCannotBeAppealed() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        // ck_manual_correction_corrected pide autor y fecha juntos: se borran los dos y la nota queda puesta.
        jdbc.update("UPDATE teoricos.manual_correction SET corrected_by = NULL, corrected_at = NULL "
                + "WHERE evaluation_item_id = ?", graded.evaluationItemId());

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_APPEAL_DEADLINE_PASSED));
        assertThat(appealCount()).isZero();
    }

    @Test
    @DisplayName("HU122-CA6: PostgreSQL rechaza una resolucion con una respuesta de menos de 5 caracteres sin espacios")
    void theDatabaseRejectsAShortResponse() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(), graded.openVersionId(), REASON);

        assertThatThrownBy(() -> jdbc.update("UPDATE teoricos.grade_appeal SET status = 'UPHELD', "
                + "teacher_response = '  abcd  ', resolved_by = ?, resolved_at = now()", TEACHER))
                .hasMessageContaining("ck_grade_appeal_resolution");
    }

    @Test
    @DisplayName("COR-02 / HU122-CA2: rectificar una corta no reabre el plazo de la abierta")
    void rectifyingAShortAnswerDoesNotReopenTheAppealWindow() {
        final Graded graded = gradedDelivery(seed(TEACHER, STUDENT, true), new BigDecimal("20.00"));
        correctedDaysAgo(graded, 30);
        final UUID shortCorrection = shortCorrectionOf(graded);
        queue.settle(TEACHER, shortCorrection, new BigDecimal("10.00"));

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(),
                graded.openVersionId(), REASON)).isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_APPEAL_DEADLINE_PASSED));
        assertThat(appealCount()).isZero();
    }

    @Test
    @DisplayName("COR-03 / HU122-CA1: una corta registrada en la cola no se puede apelar")
    void aRegisteredShortAnswerCannotBeAppealed() {
        final Graded graded = gradedDelivery(seed(TEACHER, STUDENT, true), new BigDecimal("20.00"));
        assertThat(shortCorrectionOf(graded)).isNotNull();

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(),
                graded.objectiveVersionId(), REASON)).isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(appealCount()).isZero();
    }

    @Test
    @DisplayName("COR-05 / HU122-CA6: mantener una nota reemplazada da 409 y deja la apelacion pendiente")
    void upholdingAReplacedScoreIsAConflict() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        final AppealResponse appeal = appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(),
                graded.openVersionId(), REASON);
        final UUID correction = jdbc.queryForObject("SELECT id FROM teoricos.manual_correction WHERE evaluation_item_id = ?",
                UUID.class, graded.evaluationItemId());
        queue.settle(TEACHER, correction, new BigDecimal("40.00"));

        assertThatThrownBy(() -> appeals.resolve(TestOrganizations.PRIMARY, TEACHER, appeal.appealId(),
                new ResolveAppealRequest(AppealDecision.UPHELD, null, RESPONSE)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(appeals.mine(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId())).singleElement()
                .satisfies(row -> assertThat(row.status()).isEqualTo(AppealStatus.PENDING));
        assertThat(openPoints(graded)).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("COR-06 / HU122-CA1: un contenido dado de baja no admite nuevas apelaciones")
    void aDeletedContentCannotReceiveNewAppeals() {
        final Graded graded = gradedDelivery(new BigDecimal("20.00"));
        jdbc.update("UPDATE teoricos.contents SET deleted_at = now() WHERE id = ?", graded.contentId());

        assertThatThrownBy(() -> appeals.appeal(TestOrganizations.PRIMARY, STUDENT, graded.deliveryId(),
                graded.openVersionId(), REASON)).isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(appealCount()).isZero();
    }

    private UUID shortCorrectionOf(final Graded graded) {
        return jdbc.queryForObject("SELECT mc.id FROM teoricos.manual_correction mc "
                + "JOIN teoricos.evaluation_item ei ON ei.id = mc.evaluation_item_id "
                + "JOIN teoricos.content_items ci ON ci.id = ei.content_item_id "
                + "WHERE ci.item_version_id = ?", UUID.class, graded.objectiveVersionId());
    }

    private static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder request, final String user,
                                                        final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.USER_ID, user).header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER);
    }

    private static void assertBadRequest(final Runnable call, final String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
            assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(ex.getReason()).contains(code);
        });
    }

    /** Corre la misma llamada en dos hilos a la vez y devuelve lo que devolvio o tiro cada uno. */
    private static List<Object> race(final Callable<?> call) throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return call.call();
                    } catch (TheoryException ex) {
                        return ex;
                    }
                }));
            }
            start.countDown();
            final List<Object> outcomes = new ArrayList<>();
            for (final Future<Object> future : futures) {
                outcomes.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private long appealCount() {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.grade_appeal", Long.class);
    }

    private long rectifiedEvents() {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event WHERE event_type = ?", Long.class,
                RECTIFIED);
    }

    private BigDecimal openPoints(final Graded graded) {
        return jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?",
                BigDecimal.class, graded.evaluationItemId());
    }

    private void correctedDaysAgo(final Graded graded, final int days) {
        jdbc.update("UPDATE teoricos.manual_correction SET corrected_at = now() - make_interval(days => ?) "
                + "WHERE evaluation_item_id = ?", days, graded.evaluationItemId());
    }

    private record Seeded(UUID contentId, UUID deliveryId, Long openVersionId, Long objectiveVersionId) {
    }

    private record Graded(UUID contentId, UUID deliveryId, Long openVersionId, Long objectiveVersionId,
                          long evaluationItemId) {
    }

    /** Una entrega con la abierta corregida por el docente: la nota del desafio queda publicada (FINAL). */
    private Graded gradedDelivery(final BigDecimal points) {
        return gradedDelivery(seed(), points);
    }

    private Graded gradedDelivery(final Seeded seeded, final BigDecimal points) {
        return gradedDelivery(TEACHER, seeded, points);
    }

    private Graded gradedDelivery(final String teacher, final Seeded seeded, final BigDecimal points) {
        closeDelivery(seeded);
        final long evaluationItemId = jdbc.queryForObject("SELECT ei.id FROM teoricos.evaluation_item ei "
                + "JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                + "WHERE e.delivery_id = ? AND ei.points_assigned = 60.00", Long.class, seeded.deliveryId());
        final UUID correctionId = jdbc.queryForObject("SELECT id FROM teoricos.manual_correction "
                + "WHERE evaluation_item_id = ?", UUID.class, evaluationItemId);
        queue.settle(teacher, correctionId, points);
        return new Graded(seeded.contentId(), seeded.deliveryId(), seeded.openVersionId(), seeded.objectiveVersionId(),
                evaluationItemId);
    }

    // Una abierta de 60 y una objetiva de 40, en un contenido diferido del docente.
    private Seeded seed() {
        return seed(TEACHER, STUDENT);
    }

    private Seeded seed(final String teacher, final String student) {
        return seed(teacher, student, false);
    }

    private Seeded seed(final String teacher, final String student, final boolean shortAnswer) {
        final ItemEntity openItem = new ItemEntity(TestOrganizations.PRIMARY, teacher, NOW);
        openItem.addVersion("Explique que es una pila", ItemType.OPEN_ANSWER,
                "{\"instructions\":\"Maximo 5 lineas\"}", "{\"rubric\":\"LIFO y tope\"}", NOW);
        final ItemVersionEntity open = items.saveAndFlush(openItem).getVersions().getFirst();
        final ItemEntity objectiveItem = new ItemEntity(TestOrganizations.PRIMARY, teacher, NOW);
        objectiveItem.addVersion("La pila es FIFO", shortAnswer ? ItemType.SHORT_ANSWER : ItemType.TRUE_FALSE, "{}",
                shortAnswer ? "{\"answers\":[\"LIFO\"]}" : "{\"correct_value\":false}", NOW);
        final ItemVersionEntity objective = items.saveAndFlush(objectiveItem).getVersions().getFirst();

        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), teacher, NOW);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(open, 1, new BigDecimal("60.00"));
        content.addItem(objective, 2, new BigDecimal("40.00"));
        final UUID contentId = contents.saveAndFlush(content).getId();

        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(contentId)
                .studentId(student)
                .presentedVersions(List.of(open.getId(), objective.getId()).toString())
                .answers("[{\"item_version_id\":" + open.getId() + ",\"response\":{\"answer\":\"Una estructura LIFO\"}},"
                        + "{\"item_version_id\":" + objective.getId() + ",\"response\":"
                        + (shortAnswer ? "{\"answer\":\"LIFO\"}" : "{\"value\":false}") + "}]")
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        return new Seeded(contentId, deliveryId, open.getId(), objective.getId());
    }

    private void closeDelivery(final Seeded seeded) {
        closure.dispatch(new ClosureDispatchRequest(seeded.deliveryId(), null,
                new ContentBindingDto(seeded.contentId(), 1)));
    }
}
