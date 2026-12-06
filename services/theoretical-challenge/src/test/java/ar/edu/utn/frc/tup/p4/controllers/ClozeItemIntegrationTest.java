package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Pruebas de integracion HTTP y persistencia para items de tipo CLOZE (HU40).
 * Valida el ciclo completo contra base de datos real (H2):
 * - #2789: Alta valida de un item Cloze con >= 2 subtipos distintos en el banco del profesor.
 * - #2791: Rechazo 400 y rollback cuando la suma de puntajes parciales no coincide con el total.
 * - #2790: Rechazo 400 y rollback ante subtipo inexistente senalando el hueco especifico.
 */
@SpringBootTest
@DisplayName("Cloze Item Integration Tests")
class ClozeItemIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER = "3bbacf89-5506-5b72-9e08-604f8c957d8e";
    private static final String ROLE = "PROFESSOR";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ItemVersionRepository itemVersionRepository;
    @Autowired
    private ItemAuditRepository itemAuditRepository;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private MockMvc mockMvc;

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
    @DisplayName("#2789 - Alta valida de un item Cloze con >= 2 subtipos distintos se persiste en BD")
    void validClozeItemWithTwoDistinctSubtypes_isPersisted() throws Exception {
        final String statement = "Complete the programming concepts in the following text:";
        final String body = """
                {
                  "type": "CLOZE",
                  "statement": "%s",
                  "payload": {
                    "text": "Java runs on the ___ and String immutability is ___.",
                    "blanks": [
                      { "payload": { "options": ["JVM", "CLR", "V8"] } },
                      { "payload": {} }
                    ]
                  },
                  "criterion": {
                    "total_points": 100.00,
                    "blanks": [
                      {
                        "type": "MULTIPLE_CHOICE",
                        "points": 60.00,
                        "criterion": { "correct_index": 0 }
                      },
                      {
                        "type": "TRUE_FALSE",
                        "points": 40.00,
                        "criterion": { "correct_value": true }
                      }
                    ]
                  }
                }
                """.formatted(statement);

        final ResultActions result = mockMvc.perform(asTeacher(post(BASE_URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CLOZE"))
                .andExpect(jsonPath("$.version_number").value(1))
                .andExpect(jsonPath("$.total_versions").value(1));

        final JsonNode responseJson = objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
        final Long itemId = responseJson.get("item_id").asLong();
        final Long itemVersionId = responseJson.get("item_version_id").asLong();

        final ItemEntity item = itemRepository.findById(itemId).orElseThrow();
        assertThat(item.getAuthorId()).isEqualTo(TEACHER);
        assertThat(item.getDeletedAt()).isNull();

        final ItemVersionEntity version = itemVersionRepository.findById(itemVersionId).orElseThrow();
        assertThat(version.getType()).isEqualTo(ItemType.CLOZE);
        assertThat(version.getStatement()).isEqualTo(statement);
        assertThat(version.getVersionNumber()).isEqualTo(1);
        assertThat(version.getPayload()).contains("JVM").contains("options");
        assertThat(version.getCriterion()).contains("correct_index").contains("correct_value");
    }

    @Test
    @DisplayName("#2791 - Rechazo cuando los puntajes parciales no suman el total del item: 400 y no persiste nada")
    void invalidPointsSum_isRejectedAndPersistsNothing() throws Exception {
        final String body = """
                {
                  "type": "CLOZE",
                  "statement": "Mismatched points cloze question.",
                  "payload": {
                    "text": "Gap 1: ___ and Gap 2: ___.",
                    "blanks": [
                      { "payload": { "options": ["A", "B"] } },
                      { "payload": {} }
                    ]
                  },
                  "criterion": {
                    "total_points": 100.00,
                    "blanks": [
                      {
                        "type": "MULTIPLE_CHOICE",
                        "points": 30.00,
                        "criterion": { "correct_index": 0 }
                      },
                      {
                        "type": "TRUE_FALSE",
                        "points": 40.00,
                        "criterion": { "correct_value": true }
                      }
                    ]
                  }
                }
                """;

        mockMvc.perform(asTeacher(post(BASE_URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("criterion.blanks")))
                .andExpect(jsonPath("$.message").value(containsString("item.criterion.cloze.points_sum_mismatch")));

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
    }

    @Test
    @DisplayName("#2790 - Rechazo de subtipo inexistente senalando el hueco especifico: 400 y no persiste nada")
    void invalidSubtype_isRejectedAndPersistsNothing() throws Exception {
        final String body = """
                {
                  "type": "CLOZE",
                  "statement": "Unsupported subtype cloze question.",
                  "payload": {
                    "text": "Gap 0: ___ and Gap 1: ___.",
                    "blanks": [
                      { "payload": { "options": ["A", "B"] } },
                      { "payload": {} }
                    ]
                  },
                  "criterion": {
                    "total_points": 100.00,
                    "blanks": [
                      {
                        "type": "MULTIPLE_CHOICE",
                        "points": 50.00,
                        "criterion": { "correct_index": 0 }
                      },
                      {
                        "type": "INVALID_UNKNOWN_SUBTYPE",
                        "points": 50.00,
                        "criterion": {}
                      }
                    ]
                  }
                }
                """;

        mockMvc.perform(asTeacher(post(BASE_URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("criterion.blanks[1].type")))
                .andExpect(jsonPath("$.message").value(containsString("item.criterion.cloze.unsupported_subtype")));

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder builder) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, ROLE);
    }
}

