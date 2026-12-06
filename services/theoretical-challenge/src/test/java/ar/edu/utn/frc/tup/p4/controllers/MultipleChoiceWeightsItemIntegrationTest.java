package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU69 / Moodle: alta de opcion multiple por pesos con decimales de hasta 5 cifras, contra la base
 * de verdad (H2). Los pesos viajan por el endpoint, se guardan, se releen con sus 5 decimales y un
 * peso con 6 decimales se rechaza con 400 en la ruta del criterio, sin persistir nada.
 */
@SpringBootTest
class MultipleChoiceWeightsItemIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER = "ef339451-7a9d-555c-9ca8-0e7ca07e000b";
    private static final String STATEMENT = "Marque las opciones correctas de la lista";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ItemVersionRepository itemVersionRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        // HU20: los repositorios ya no borran; se limpia con SQL, como el resto de los tests.
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    @DisplayName("Pesos con 5 decimales (33,33333 x2, 33,33334 y -83,33333): se dan de alta y se releen exactos")
    void weightsWithFiveDecimalsAreStoredAndReadBackExact() throws Exception {
        final JsonNode created = create("""
                {"type": "MULTIPLE_CHOICE", "statement": "%s",
                 "payload": {"options": ["Opcion A", "Opcion B", "Opcion C", "Opcion D"]},
                 "criterion": {"weights": [33.33333, 33.33333, 33.33334, -83.33333]}}
                """.formatted(STATEMENT));
        final long itemId = created.get("item_id").asLong();
        final long versionId = created.get("item_version_id").asLong();

        assertThat(created.at("/criterion/weights/0").decimalValue()).isEqualByComparingTo("33.33333");
        assertThat(created.at("/criterion/weights/3").decimalValue()).isEqualByComparingTo("-83.33333");

        final JsonNode stored = objectMapper.readTree(itemVersionRepository.findById(versionId).orElseThrow()
                .getCriterion());
        assertThat(stored.at("/weights/0").decimalValue()).isEqualByComparingTo("33.33333");
        assertThat(stored.at("/weights/2").decimalValue()).isEqualByComparingTo("33.33334");
        assertThat(stored.at("/weights/3").decimalValue()).isEqualByComparingTo("-83.33333");

        final JsonNode reread = objectMapper.readTree(mockMvc.perform(asTeacher(get(BASE_URL + "/" + itemId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(reread.at("/criterion/weights/0").decimalValue()).isEqualByComparingTo("33.33333");
        assertThat(reread.at("/criterion/weights/1").decimalValue()).isEqualByComparingTo("33.33333");
        assertThat(reread.at("/criterion/weights/2").decimalValue()).isEqualByComparingTo("33.33334");
        assertThat(reread.at("/criterion/weights/3").decimalValue()).isEqualByComparingTo("-83.33333");
    }

    @Test
    @DisplayName("Un peso con 6 decimales se rechaza con 400 en criterion.weights, y no se persiste nada")
    void aWeightWithSixDecimalsIsRejected() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "MULTIPLE_CHOICE", "statement": "%s",
                         "payload": {"options": ["Opcion A", "Opcion B", "Opcion C", "Opcion D"]},
                         "criterion": {"weights": [33.333333, 33.33333, 33.33334, -83.33333]}}
                        """.formatted(STATEMENT)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString(
                        "criterion.weights: item.criterion.multiple_choice.weights_out_of_range")));

        assertThat(itemVersionRepository.count()).isZero();
    }

    private JsonNode create(final String body) throws Exception {
        final String response = mockMvc.perform(asTeacher(post(BASE_URL))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("MULTIPLE_CHOICE"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response);
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder builder) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
