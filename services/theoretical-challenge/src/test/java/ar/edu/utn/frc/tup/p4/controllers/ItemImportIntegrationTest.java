package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU84 - Importar del generador de Tema 07 no deja preguntas repetidas en el banco.
 *
 * <p>Con beans reales sobre H2: el alta con {@code origin} devuelve el item que ya estaba en lugar
 * de crear otro. Las dos importaciones simultaneas dependen del indice parcial de PostgreSQL y se
 * prueban en {@code ItemImportPostgresTest}.</p>
 */
@SpringBootTest
class ItemImportIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER_ONE = "8f53385d-cb23-5f18-a9a4-35540463645e";
    private static final String TEACHER_TWO = "2c78f9cd-e972-5b2e-ba99-0f55d50addfd";

    /** Pregunta de opcion multiple tal como la convierte el front desde el borrador de Tema 07. */
    private static final String IMPORTED = """
            {
              "statement": "%s",
              "type": "MULTIPLE_CHOICE",
              "payload": {"options": ["FIFO", "LIFO", "Aleatoria", "Por prioridad"]},
              "criterion": {"correct_index": 1}%s
            }""";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ItemAuditRepository itemAuditRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;

    private final UUID request = UUID.randomUUID();

    /** HU91 (D1): la cohorte del pedido de generacion, que viaja con el origen. HU111: es el curso del banco. */
    private final UUID cohort = COURSE;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .defaultRequest(get("/").param("cohortId", COURSE.toString()))
                .apply(springSecurity())
                .build();
        this.jdbc.update("DELETE FROM teoricos.item_audit");
        this.jdbc.update("DELETE FROM teoricos.item_versions");
        this.jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    @DisplayName("HU84 CA1 - un alta con un origin nuevo responde 201 y guarda el origen")
    void aNewOriginCreatesTheItemAndKeepsItsOrigin() throws Exception {
        final long itemId = itemIdOf(importQuestion(TEACHER_ONE, "Que politica sigue una pila?", origin(request, 3))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origin.generation_request_id").value(request.toString()))
                .andExpect(jsonPath("$.origin.position").value(3))
                .andExpect(jsonPath("$.origin.course_cohort_id").value(cohort.toString())));

        final ItemEntity stored = itemRepository.findById(itemId).orElseThrow();
        assertThat(stored.getOriginGenerationRequestId()).isEqualTo(request);
        assertThat(stored.getOriginPosition()).isEqualTo(3);
        assertThat(stored.getOriginCourseCohortId()).isEqualTo(cohort);

        mockMvc.perform(asUser(get(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.origin.generation_request_id").value(request.toString()))
                .andExpect(jsonPath("$.origin.position").value(3))
                .andExpect(jsonPath("$.origin.course_cohort_id").value(cohort.toString()));
    }

    @Test
    @DisplayName("HU84 CA2 - un origin ya importado por el mismo profesor responde 200 con el mismo item")
    void aRepeatedOriginReturnsTheSameItemWithoutCreatingAnother() throws Exception {
        final long first = itemIdOf(importQuestion(TEACHER_ONE, "Que politica sigue una pila?", origin(request, 3))
                .andExpect(status().isCreated()));

        final long second = itemIdOf(importQuestion(TEACHER_ONE, "Que politica sigue una pila?", origin(request, 3))
                .andExpect(status().isOk()));

        assertThat(second).isEqualTo(first);
        assertThat(itemRepository.count()).isEqualTo(1);
        assertThat(itemAuditRepository.findAll())
                .filteredOn(audit -> audit.getOperation() == AuditOperation.CREATE)
                .hasSize(1);
    }

    @Test
    @DisplayName("HU84 CA2 - el item ya importado no se modifica aunque la pregunta llegue corregida")
    void aRepeatedOriginDoesNotOverwriteTheExistingItem() throws Exception {
        final long first = itemIdOf(importQuestion(TEACHER_ONE, "Version 1 del enunciado", origin(request, 3))
                .andExpect(status().isCreated()));

        importQuestion(TEACHER_ONE, "Version 2 del enunciado", origin(request, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(first))
                .andExpect(jsonPath("$.statement").value("Version 1 del enunciado"))
                .andExpect(jsonPath("$.version_number").value(1));
    }

    @Test
    @DisplayName("HU84 CA2 - otra posicion del mismo pedido es otra pregunta y se crea")
    void anotherPositionOfTheSameRequestIsAnotherItem() throws Exception {
        final long third = itemIdOf(importQuestion(TEACHER_ONE, "Pregunta 3", origin(request, 3))
                .andExpect(status().isCreated()));
        final long fourth = itemIdOf(importQuestion(TEACHER_ONE, "Pregunta 4", origin(request, 4))
                .andExpect(status().isCreated()));

        assertThat(fourth).isNotEqualTo(third);
    }

    @Test
    @DisplayName("HU84 CA3 - el mismo origin usado por otro profesor crea su propio item")
    void anotherTeacherImportingTheSameOriginGetsItsOwnItem() throws Exception {
        final long mine = itemIdOf(importQuestion(TEACHER_ONE, "Que politica sigue una pila?", origin(request, 3))
                .andExpect(status().isCreated()));

        final long theirs = itemIdOf(importQuestion(TEACHER_TWO, "Que politica sigue una pila?", origin(request, 3))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author_id").value(TEACHER_TWO)));

        assertThat(theirs).isNotEqualTo(mine);
    }

    @Test
    @DisplayName("HU84 CA5 - despues de borrar un item importado, volver a importarlo responde 201")
    void aDeletedImportCanBeImportedAgain() throws Exception {
        final long deleted = itemIdOf(importQuestion(TEACHER_ONE, "Que politica sigue una pila?", origin(request, 3))
                .andExpect(status().isCreated()));
        mockMvc.perform(asUser(delete(BASE_URL + "/" + deleted), TEACHER_ONE))
                .andExpect(status().isNoContent());

        final long again = itemIdOf(importQuestion(TEACHER_ONE, "Que politica sigue una pila?", origin(request, 3))
                .andExpect(status().isCreated()));

        assertThat(again).isNotEqualTo(deleted);
    }

    @Test
    @DisplayName("HU84 CA6 - un origin sin position responde 400 y no crea nada")
    void anOriginWithoutPositionIsRejected() throws Exception {
        importQuestion(TEACHER_ONE, "Sin posicion", ",\"origin\": {\"generation_request_id\": \"" + request + "\", \"course_cohort_id\": \"" + cohort + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("item.origin.position.required")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU84 CA6 - un origin sin generation_request_id responde 400 y no crea nada")
    void anOriginWithoutRequestIsRejected() throws Exception {
        importQuestion(TEACHER_ONE, "Sin pedido", ",\"origin\": {\"position\": 3, \"course_cohort_id\": \"" + cohort + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value(containsString("item.origin.generation_request_id.required")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU84 CA6 - una position menor que 1 responde 400 y no crea nada")
    void aPositionBelowOneIsRejected() throws Exception {
        importQuestion(TEACHER_ONE, "Posicion cero", origin(request, 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("item.origin.position.min")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU84 CA6 - un generation_request_id que no es un UUID responde 400 y no crea nada")
    void aRequestThatIsNotAUuidIsRejected() throws Exception {
        importQuestion(TEACHER_ONE, "Pedido invalido",
                ",\"origin\": {\"generation_request_id\": \"no-es-un-uuid\", \"position\": 3, \"course_cohort_id\": \"" + cohort + "\"}")
                .andExpect(status().isBadRequest());

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU111 - un origin sin course_cohort_id toma el curso del banco en el que se importa")
    void anOriginWithoutCohortTakesTheCourse() throws Exception {
        final long itemId = itemIdOf(importQuestion(TEACHER_ONE, "Sin cohorte", originWithoutCohort(3))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origin.generation_request_id").value(request.toString()))
                .andExpect(jsonPath("$.origin.course_cohort_id").value(COURSE.toString())));

        assertThat(itemRepository.findById(itemId).orElseThrow().getOriginCourseCohortId()).isEqualTo(COURSE);
    }

    @Test
    @DisplayName("HU91 - reimportar con la cohorte la completa en el item anterior a HU111 que no la tenia, y queda auditado")
    void reimportingWithTheCohortCompletesIt() throws Exception {
        final long itemId = itemIdOf(importQuestion(TEACHER_ONE, "Sin cohorte", originWithoutCohort(3))
                .andExpect(status().isCreated()));
        // Desde HU111 toda importacion nueva trae cohorte: solo un item anterior puede no tenerla.
        final ItemEntity legacy = itemRepository.findById(itemId).orElseThrow();
        legacy.setOriginCourseCohortId(null);
        itemRepository.save(legacy);

        importQuestion(TEACHER_ONE, "Sin cohorte", origin(request, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(itemId))
                .andExpect(jsonPath("$.origin.course_cohort_id").value(cohort.toString()));

        assertThat(itemRepository.findById(itemId).orElseThrow().getOriginCourseCohortId()).isEqualTo(cohort);
        assertThat(itemAuditRepository.findAll()).extracting(audit -> audit.getOperation())
                .containsExactlyInAnyOrder(AuditOperation.CREATE, AuditOperation.UPDATE);
    }

    @Test
    @DisplayName("HU91 / HU111 - reimportar con otra cohorte da 400 y no pisa la que ya tenia el item")
    void reimportingNeverOverwritesTheCohort() throws Exception {
        final long itemId = itemIdOf(importQuestion(TEACHER_ONE, "Con cohorte", origin(request, 3))
                .andExpect(status().isCreated()));

        importQuestion(TEACHER_ONE, "Con cohorte", ",\"origin\": {\"generation_request_id\": \"" + request
                + "\", \"position\": 3, \"course_cohort_id\": \"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isBadRequest());

        assertThat(itemRepository.findById(itemId).orElseThrow().getOriginCourseCohortId()).isEqualTo(cohort);
        assertThat(itemAuditRepository.findAll()).extracting(audit -> audit.getOperation())
                .containsExactly(AuditOperation.CREATE);
    }

    @Test
    @DisplayName("HU91 D1 - un course_cohort_id que no es un UUID responde 400 y no crea nada")
    void aCohortThatIsNotAUuidIsRejected() throws Exception {
        importQuestion(TEACHER_ONE, "Cohorte invalida", ",\"origin\": {\"generation_request_id\": \"" + request
                + "\", \"position\": 3, \"course_cohort_id\": \"no-es-un-uuid\"}")
                .andExpect(status().isBadRequest());

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU84 CA7 - un alta sin origin se comporta como antes: 201 cada vez y sin origin en la respuesta")
    void anItemWithoutOriginIsCreatedAsBefore() throws Exception {
        importQuestion(TEACHER_ONE, "Cargada a mano", "")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origin").doesNotExist());
        importQuestion(TEACHER_ONE, "Cargada a mano", "")
                .andExpect(status().isCreated());

        assertThat(itemRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("HU84 - un alumno no puede importar preguntas al banco (HU18)")
    void aStudentCannotImport() throws Exception {
        mockMvc.perform(post(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "e050c47a-d7f2-5899-87e9-5bc121176c08")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(IMPORTED.formatted("Del alumno", origin(request, 1))))
                .andExpect(status().isForbidden());

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU108 (#8212) - una pregunta del generador queda como GENERATOR aunque el pedido diga FILE: "
            + "el origen lo decide el servicio, no el cliente")
    void aGeneratorImportIsAlwaysMarkedAsGenerated() throws Exception {
        final String claimsFile = ",\"origin\": {\"generation_request_id\": \"" + request + "\", \"position\": 1, "
                + "\"course_cohort_id\": \"" + cohort + "\", \"source\": \"FILE\"}";

        final long itemId = itemIdOf(importQuestion(TEACHER_ONE, "Que politica sigue una pila?", claimsFile)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origin.source").value("GENERATOR")));

        assertThat(itemRepository.findById(itemId).orElseThrow().getOriginSource())
                .isEqualTo(ItemOriginSource.GENERATOR);
        mockMvc.perform(asUser(get(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.origin.source").value("GENERATOR"));
    }

    private String origin(final UUID generationRequestId, final int position) {
        return ",\"origin\": {\"generation_request_id\": \"" + generationRequestId + "\", \"position\": " + position
                + ", \"course_cohort_id\": \"" + cohort + "\"}";
    }

    private String originWithoutCohort(final int position) {
        return ",\"origin\": {\"generation_request_id\": \"" + request + "\", \"position\": " + position + "}";
    }

    private ResultActions importQuestion(final String userId, final String statement, final String origin)
            throws Exception {
        return mockMvc.perform(asUser(post(BASE_URL), userId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(IMPORTED.formatted(statement, origin)));
    }

    private long itemIdOf(final ResultActions result) throws Exception {
        final String body = result.andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("item_id").asLong();
    }

    private MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder builder, final String userId) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
