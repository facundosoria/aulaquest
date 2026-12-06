package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Penalizaciones (2026-11-12) - La biblioteca de penalizaciones del curso, de punta a punta sobre H2 y con Cursos
 * simulado: es la de criterios y rubricas con otro tipo, asi que se prueba lo propio (rutas, reglas y codigos
 * {@code penalties_*}, suma hasta 100) y que las dos bibliotecas no se cruzan.
 */
@SpringBootTest
class SavedPenaltyLibraryIntegrationTest {

    private static final String TEACHER = "11111111-1111-1111-1111-111111111111";
    private static final String READ_ONLY = "33333333-3333-3333-3333-333333333333";
    private static final String STRANGER = "44444444-4444-4444-4444-444444444444";
    private static final UUID COURSE = UUID.fromString("aaaaaaaa-0000-0000-0000-0000000000e4");
    private static final String BASE = "/api/theoretical-challenge/courses/" + COURSE;
    private static final String PENALTIES = BASE + "/saved-penalties";
    private static final String SETS = BASE + "/saved-penalty-sets";
    private static final String CRITERIA = BASE + "/saved-criteria";
    private static final String RUBRICS = BASE + "/saved-rubrics";
    private static final String NO_EXAMPLE = "{\"key\":\"sin_ejemplo\",\"name\":\"Sin ejemplo\","
            + "\"description\":\"La respuesta tiene que traer un ejemplo\"}";
    private static final String TOTAL = "$.total_elements";
    private static final String FIELD = "$.errors[0].field";
    private static final String RULE = "$.errors[0].params.rule";
    private static final String CODE = "item.criterion.open_answer.";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private G02Port courses;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cleanUp();
        teaches(TEACHER, CohortRole.PROFESSOR, true);
        teaches(READ_ONLY, CohortRole.PROFESSOR_READ_ONLY, false);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.saved_rubric_criterion");
        jdbc.update("DELETE FROM teoricos.saved_rubric_version");
        jdbc.update("DELETE FROM teoricos.saved_rubric");
        jdbc.update("DELETE FROM teoricos.saved_criterion_version");
        jdbc.update("DELETE FROM teoricos.saved_criterion");
    }

    @Test
    @DisplayName("Penalizaciones - una penalizacion se guarda sola, se edita con version nueva y se borra, sin aparecer "
            + "en la biblioteca de criterios")
    void aPenaltyIsSavedOnItsOwnAndApartFromCriteria() throws Exception {
        final String id = create(PENALTIES, NO_EXAMPLE).get("id").stringValue();

        mockMvc.perform(as(get(PENALTIES + "/" + id), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.key").value("sin_ejemplo"));
        mockMvc.perform(json(put(PENALTIES + "/" + id), TEACHER, "{\"key\":\"sin_ejemplo\",\"name\":\"Sin ejemplo\","
                        + "\"description\":\"Trae un ejemplo de codigo\",\"expected_version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        // La otra biblioteca no la ve, ni en el buscador ni por su id.
        mockMvc.perform(as(get(CRITERIA), TEACHER)).andExpect(jsonPath(TOTAL).value(0));
        mockMvc.perform(as(get(CRITERIA + "/" + id), TEACHER)).andExpect(status().isNotFound());
        mockMvc.perform(as(delete(CRITERIA + "/" + id), TEACHER)).andExpect(status().isNotFound());
        mockMvc.perform(as(get(PENALTIES).param("q", "EJEMPLO"), TEACHER)).andExpect(jsonPath(TOTAL).value(1));

        mockMvc.perform(as(delete(PENALTIES + "/" + id), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(as(get(PENALTIES + "/" + id), TEACHER)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Penalizaciones / H-39 - las claves de penalizaciones no chocan con las de criterios, pero no se repiten "
            + "entre penalizaciones (library.penalty.key_taken)")
    void keysAreUniquePerLibrary() throws Exception {
        final String body = "{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Algo\"}";
        create(CRITERIA, body);
        create(PENALTIES, body);

        mockMvc.perform(json(post(PENALTIES), TEACHER, body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(FIELD).value("key"))
                .andExpect(jsonPath(RULE).value("library.penalty.key_taken"));
    }

    @Test
    @DisplayName("Penalizaciones - una penalizacion suelta usa las reglas de la pregunta con sus codigos penalties_*")
    void aPenaltyUsesTheItemRules() throws Exception {
        mockMvc.perform(json(post(PENALTIES), TEACHER, "{\"key\":\"Con Espacios\",\"name\":\"A\",\"description\":\"B\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(FIELD).value("key"))
                .andExpect(jsonPath(RULE).value(CODE + "penalties_key_invalid"));
        mockMvc.perform(json(post(PENALTIES), TEACHER, "{\"key\":\"a\",\"name\":\"A\",\"description\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(FIELD).value("description"))
                .andExpect(jsonPath(RULE).value(CODE + "penalties_description_required"));
    }

    @Test
    @DisplayName("Penalizaciones - un conjunto guarda cada penalizacion nueva suelta, y no aparece entre las rubricas")
    void aSetSavesEachNewPenaltyOnItsOwn() throws Exception {
        final JsonNode set = create(SETS, setBody("Formato", 30, 30));

        assertThat(set.get("version").asInt()).isEqualTo(1);
        assertThat(set.get("penalties")).hasSize(2);
        assertThat(set.get("penalties").get(0).get("weight").decimalValue()).isEqualByComparingTo("30");
        assertThat(set.get("penalties").get(0).get("saved_penalty_version").asInt()).isEqualTo(1);
        final String penaltyId = set.get("penalties").get(0).get("saved_penalty_id").stringValue();
        mockMvc.perform(as(get(PENALTIES + "/" + penaltyId), TEACHER)).andExpect(status().isOk());
        mockMvc.perform(as(get(PENALTIES), TEACHER)).andExpect(jsonPath(TOTAL).value(2));
        mockMvc.perform(as(get(CRITERIA), TEACHER)).andExpect(jsonPath(TOTAL).value(0));
        mockMvc.perform(as(get(RUBRICS), TEACHER)).andExpect(jsonPath(TOTAL).value(0));
        mockMvc.perform(as(get(RUBRICS + "/" + set.get("id").stringValue()), TEACHER))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(get(SETS).param("q", "formato"), TEACHER))
                .andExpect(jsonPath(TOTAL).value(1))
                .andExpect(jsonPath("$.content[0].penalties[1].key").value("p1"));
    }

    @Test
    @DisplayName("Penalizaciones - editar un conjunto reenviando sus penalizaciones crea una version sin duplicarlas")
    void editingASetReusesItsPenalties() throws Exception {
        final JsonNode set = create(SETS, setBody("Formato", 30));
        final JsonNode first = set.get("penalties").get(0);
        final String edited = "{\"name\":\"Formato\",\"expected_version\":1,\"penalties\":[{\"saved_penalty_id\":\""
                + first.get("saved_penalty_id").stringValue() + "\",\"saved_penalty_version\":1,\"key\":\"p0\","
                + "\"name\":\"Penalizacion 0\",\"description\":\"Regla 0\",\"weight\":45}]}";

        mockMvc.perform(json(put(SETS + "/" + set.get("id").stringValue()), TEACHER, edited))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.penalties[0].weight").value(45));
        mockMvc.perform(as(get(PENALTIES), TEACHER)).andExpect(jsonPath(TOTAL).value(1));
    }

    @Test
    @DisplayName("Penalizaciones - un conjunto que suma mas de 100, o sin penalizaciones, es 400 con su campo")
    void aSetFollowsTheSumRule() throws Exception {
        mockMvc.perform(json(post(SETS), TEACHER, setBody("Mucho", 60, 40.01)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(FIELD).value("penalties"))
                .andExpect(jsonPath(RULE).value(CODE + "penalties_weights_sum"));
        mockMvc.perform(json(post(SETS), TEACHER, setBody("Vacio")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(FIELD).value("penalties"))
                .andExpect(jsonPath(RULE).value("library.penalty_set.content_required"));
        // Exactamente 100 es valido.
        create(SETS, setBody("Todo", 60, 40));
    }

    @Test
    @DisplayName("Penalizaciones - un conjunto que nombra un criterio guardado como penalizacion es 422 "
            + "library.penalty.not_found, en su campo")
    void aSetCannotUseASavedCriterion() throws Exception {
        final String criterionId = create(CRITERIA, NO_EXAMPLE).get("id").stringValue();
        final String body = "{\"name\":\"Cruzado\",\"penalties\":[{\"saved_penalty_id\":\"" + criterionId + "\","
                + "\"saved_penalty_version\":1,\"key\":\"sin_ejemplo\",\"name\":\"Sin ejemplo\","
                + "\"description\":\"La respuesta tiene que traer un ejemplo\",\"weight\":20}]}";

        mockMvc.perform(json(post(SETS), TEACHER, body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath(FIELD).value("penalties[0].saved_penalty_id"))
                .andExpect(jsonPath(RULE).value("library.penalty.not_found"));
    }

    @Test
    @DisplayName("Penalizaciones / HU111 - un docente de solo lectura la ve pero no escribe (403); quien no es docente "
            + "del curso recibe 404")
    void onlyTeachersOfTheCourseUseIt() throws Exception {
        mockMvc.perform(as(get(PENALTIES), READ_ONLY)).andExpect(status().isOk());
        mockMvc.perform(json(post(PENALTIES), READ_ONLY, NO_EXAMPLE)).andExpect(status().isForbidden());
        mockMvc.perform(json(post(SETS), READ_ONLY, setBody("Formato", 10))).andExpect(status().isForbidden());
        mockMvc.perform(as(get(PENALTIES), STRANGER)).andExpect(status().isNotFound());
        mockMvc.perform(as(get(SETS), STRANGER)).andExpect(status().isNotFound());
    }

    private static String setBody(final String name, final double... weights) {
        final StringBuilder penalties = new StringBuilder();
        for (int i = 0; i < weights.length; i++) {
            if (i > 0) {
                penalties.append(',');
            }
            penalties.append("{\"key\":\"p").append(i).append("\",\"name\":\"Penalizacion ").append(i)
                    .append("\",\"description\":\"Regla ").append(i).append("\",\"weight\":").append(weights[i])
                    .append('}');
        }
        return "{\"name\":\"" + name + "\",\"penalties\":[" + penalties + "]}";
    }

    private JsonNode create(final String path, final String body) throws Exception {
        final String response = mockMvc.perform(json(post(path), TEACHER, body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response);
    }

    private void teaches(final String user, final CohortRole role, final boolean canWrite) {
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(COURSE), eq(UUID.fromString(user))))
                .thenReturn(Optional.of(new CohortMembership(COURSE, role, true, canWrite)));
    }

    private static MockHttpServletRequestBuilder json(final MockHttpServletRequestBuilder builder,
                                                      final String user, final String body) {
        return as(builder, user).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder builder, final String user) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
