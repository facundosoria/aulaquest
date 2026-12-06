package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * La previsualizacion de un archivo, la importacion de las preguntas elegidas y su categoria por fila, por HTTP y con
 * beans reales sobre H2.
 */
@SpringBootTest
class ItemFileImportPreviewIntegrationTest {

    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000333");
    private static final String URL = "/api/theoretical-challenge/items/imports";
    private static final String TEACHER = "5c0b7c55-6a8e-4f3b-9b44-0c4a2b1d0333";
    private static final String FILE = "type,statement,correct_value,category,subcategory\n"
            + "TRUE_FALSE,HTTP usa TCP,true,Redes,TCP\n"
            + "TRUE_FALSE,UDP garantiza el orden,false,redes,\n"
            + "TRUE_FALSE,Mal escrita,quizas,Redes,\n"
            + "TRUE_FALSE,Sin categoria,true,,\n";

    /** La pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private ItemRepository items;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        jdbc.update("DELETE FROM teoricos.item_category_links");
        jdbc.update("DELETE FROM teoricos.item_categories");
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    @DisplayName("Previsualizacion - muestra cada pregunta con su estado y sus categorias sin crear preguntas ni categorias")
    void thePreviewShowsEachQuestionWithoutCreatingAnything() throws Exception {
        final JsonNode preview = read(mvc.perform(asTeacher(upload(URL + "/preview"), "PROFESSOR"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

        assertThat(preview.path("processed_count").asInt()).isEqualTo(4);
        assertThat(preview.path("valid_count").asLong()).isEqualTo(3);
        assertThat(preview.path("invalid_count").asLong()).isEqualTo(1);
        final JsonNode first = preview.path("rows").get(0);
        assertThat(first.path("row_number").asLong()).isEqualTo(2);
        assertThat(first.path("status").asString("")).isEqualTo("VALID");
        assertThat(first.path("type").asString("")).isEqualTo("TRUE_FALSE");
        assertThat(first.path("statement").asString("")).isEqualTo("HTTP usa TCP");
        assertThat(first.path("criterion").path("correct_value").asBoolean()).isTrue();
        final JsonNode category = first.path("categories").get(0);
        assertThat(category.path("category").asString("")).isEqualTo("Redes");
        assertThat(category.path("subcategory").asString("")).isEqualTo("TCP");
        assertThat(category.path("category_status").asString("")).isEqualTo("NEW");
        assertThat(category.path("subcategory_status").asString("")).isEqualTo("NEW");
        final JsonNode invalid = preview.path("rows").get(2);
        assertThat(invalid.path("status").asString("")).isEqualTo("INVALID");
        assertThat(invalid.path("errors").get(0).path("field").asString("")).isEqualTo("correct_value");
        assertThat(preview.path("rows").get(3).path("categories").isEmpty()).isTrue();
        assertThat(items.count()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_categories", Long.class)).isZero();
    }

    @Test
    @DisplayName("Seleccion - importar las filas elegidas crea solo esas y las deja en su categoria, creada una vez")
    void importingTheChosenRowsPlacesThemInTheirCategory() throws Exception {
        final JsonNode result = read(mvc.perform(asTeacher(upload(URL).param("rows", "2,3"), "PROFESSOR"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

        assertThat(result.path("processed_count").asInt()).isEqualTo(2);
        assertThat(result.path("added_count").asInt()).isEqualTo(2);
        assertThat(items.count()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT name FROM teoricos.item_categories ORDER BY id", String.class))
                .containsExactly("Redes", "TCP");
        assertThat(jdbc.queryForList("SELECT c.name FROM teoricos.item_category_links l JOIN teoricos.item_categories c "
                + "ON c.id = l.category_id ORDER BY l.item_id", String.class)).containsExactly("TCP", "Redes");

        // Una segunda previsualizacion ya ve la categoria y las preguntas importadas.
        final JsonNode again = read(mvc.perform(asTeacher(upload(URL + "/preview"), "PROFESSOR"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(again.path("rows").get(0).path("status").asString("")).isEqualTo("DUPLICATE");
        final JsonNode existing = again.path("rows").get(0).path("categories").get(0);
        assertThat(existing.path("category_status").asString("")).isEqualTo("EXISTING");
        assertThat(existing.path("subcategory_status").asString("")).isEqualTo("EXISTING");
    }

    @Test
    @DisplayName("Seleccion - una fila que no esta en el archivo es un 400 de rows y no importa nada")
    void aRowThatIsNotInTheFileIsABadRequest() throws Exception {
        mvc.perform(asTeacher(upload(URL).param("rows", "2,9"), "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rows"))
                .andExpect(jsonPath("$.errors[0].params.rule").value("item_import.rows.unknown"))
                .andExpect(jsonPath("$.message").value("rows: item_import.rows.unknown; rows: 9"));

        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("Formatos - cada formato dice sus extensiones y sus tipos; GIFT no ordena y JSON admite todos")
    void everyFormatTellsItsExtensionsAndTypes() throws Exception {
        final JsonNode formats = read(mvc.perform(get(URL + "/formats")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

        assertThat(formats.findValuesAsString("format")).containsExactly("csv", "xlsx", "json", "xml", "gift");
        final JsonNode gift = formats.get(4);
        assertThat(gift.path("extensions").toString()).isEqualTo("[\"gift\",\"txt\"]");
        assertThat(gift.path("types").toString()).contains("MATCHING").doesNotContain("ORDERING");
        assertThat(formats.get(0).path("types").toString()).contains("MATCHING", "ORDERING").doesNotContain("CLOZE");
        assertThat(formats.get(2).path("types").toString()).contains("CLOZE").doesNotContain("RANDOM_MATCHING");
    }

    @Test
    @DisplayName("Previsualizacion - un alumno no puede previsualizar una importacion: 403")
    void aStudentCannotPreview() throws Exception {
        mvc.perform(asTeacher(upload(URL + "/preview"), "STUDENT")).andExpect(status().isForbidden());
    }

    private JsonNode read(final String body) {
        return mapper.readTree(body);
    }

    private static MockMultipartHttpServletRequestBuilder upload(final String url) {
        return multipart(url).file(new MockMultipartFile("file", "preguntas.csv", "text/csv",
                FILE.getBytes(StandardCharsets.UTF_8)));
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request,
                                                                    final String role) {
        return (MockMultipartHttpServletRequestBuilder) request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, role);
    }
}
