package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU109 (#8222) - Importar desde Moodle por HTTP: los escenarios de la HU con Moodle XML y GIFT, sobre el mismo
 * endpoint, la misma respuesta y la misma importacion que el CSV de HU108. Los ejemplos publicados en docs son las
 * exportaciones de Moodle que se suben.
 */
@SpringBootTest
class ItemFileImportMoodleIntegrationTest {

    /** HU111: el curso del banco; la pertenencia del profesor la resuelve el guard, simulado. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000109");

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String URL = ITEMS + "/imports";
    private static final String TEACHER = "4a1f3c2e-9b7d-4e1a-8c55-1a2b3c4d5e01";
    private static final Path XML_EXAMPLE = Path.of("docs", "app_doc", "hu109-ejemplo-moodle.xml");
    private static final Path GIFT_EXAMPLE = Path.of("docs", "app_doc", "hu109-ejemplo.gift");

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
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    @DisplayName("HU109-CA1 / CA2 / escenario 1: la exportacion de Moodle XML con 15 preguntas de 5 tipos crea las 15, "
            + "cada una con su tipo")
    void aMoodleXmlExportCreatesEveryQuestion() throws Exception {
        final JsonNode result = upload(Files.readAllBytes(XML_EXAMPLE), "preguntas.xml");

        assertThat(result.path("processed_count").asInt()).isEqualTo(15);
        assertThat(result.path("added_count").asInt()).isEqualTo(15);
        assertThat(result.path("rejected_count").asInt()).isZero();
        assertThat(jdbc.queryForList("SELECT type FROM teoricos.item_versions GROUP BY type HAVING count(*) = 3",
                String.class)).containsExactlyInAnyOrder("MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_ANSWER", "NUMERIC",
                "OPEN_ANSWER");
    }

    @Test
    @DisplayName("HU109-CA2 / escenario 2: un GIFT de 10 preguntas con una de dos correctas crea las otras 9 y la informa "
            + "con su numero, su nombre de Moodle y el motivo")
    void aGiftQuestionTheBankCannotRepresentIsReported() throws Exception {
        final String gift = Files.readString(GIFT_EXAMPLE, StandardCharsets.UTF_8)
                .replace("{=Paris =París}", "{=Paris ~Lyon =Marsella}");

        final JsonNode result = upload(gift.getBytes(StandardCharsets.UTF_8), "preguntas.txt");

        assertThat(result.path("added_count").asInt()).isEqualTo(9);
        assertThat(result.path("rejected_count").asInt()).isEqualTo(1);
        final JsonNode error = result.path("errors").get(0);
        assertThat(error.path("row_number").asLong()).isEqualTo(3);
        assertThat(error.path("question_name").asString("")).isEqualTo("Capital de Francia");
        assertThat(error.path("field").asString("")).isEqualTo("criterion.correct_index");
        assertThat(error.path("params").path("rule").asString("")).isEqualTo("item_import.moodle.multiple_correct");
        assertThat(items.count()).isEqualTo(9);
    }

    @Test
    @DisplayName("HU109-CA5 / escenario 3: el enunciado con codigo queda guardado como texto, sin etiquetas y con sus "
            + "simbolos y saltos de linea")
    void aStatementWithCodeIsStoredAsText() throws Exception {
        final JsonNode result = upload(Files.readAllBytes(XML_EXAMPLE), "preguntas.xml");
        final long itemId = result.path("added").get(1).path("item_id").asLong();

        final String statement = jdbc.queryForObject("SELECT statement FROM teoricos.item_versions WHERE item_id = ?",
                String.class, itemId);
        assertThat(statement).startsWith("¿Qué imprime este código?\nfor (int i = 0; i < 3; i++) {\n")
                .contains("    if (i > 0 && i % 2 == 0) {").doesNotContain("<p>", "<pre>", "&lt;", "&amp;");
    }

    @Test
    @DisplayName("HU109-CA3 / escenario 4: una pregunta ya importada desde un CSV se informa como existente al subirla "
            + "en un GIFT")
    void aQuestionImportedFromACsvIsADuplicateInAGift() throws Exception {
        final JsonNode fromCsv = upload(("type,statement,correct_value\nTRUE_FALSE,HTTP funciona sobre TCP.,true\n")
                .getBytes(StandardCharsets.UTF_8), "preguntas.csv");

        final JsonNode fromGift = upload(("::HTTP::HTTP funciona sobre TCP. {T}\n\n::Otra::UDP ordena los paquetes. {F}\n")
                .getBytes(StandardCharsets.UTF_8), "preguntas.gift");

        assertThat(fromGift.path("added_count").asInt()).isEqualTo(1);
        assertThat(fromGift.path("duplicate_count").asInt()).isEqualTo(1);
        assertThat(fromGift.path("duplicates").get(0).path("item_id").asLong())
                .isEqualTo(fromCsv.path("added").get(0).path("item_id").asLong());
        assertThat(items.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("HU109-CA4 / escenario 5: un XML con una entidad externa se rechaza entero, sin leerla y sin crear nada")
    void anXmlWithAnExternalEntityIsRejected() throws Exception {
        final String xxe = "<?xml version=\"1.0\"?><!DOCTYPE quiz [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<quiz><question type=\"truefalse\"><name><text>&x;</text></name></question></quiz>";

        mvc.perform(asTeacher(file(xxe.getBytes(StandardCharsets.UTF_8), "preguntas.xml")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.file.malformed"));
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU109-CA1: el ejemplo de GIFT publicado se importa entero, una pregunta por cada una del archivo")
    void thePublishedGiftExampleImportsCleanly() throws Exception {
        final JsonNode result = upload(Files.readAllBytes(GIFT_EXAMPLE), "hu109-ejemplo.gift");

        assertThat(result.path("added_count").asInt()).isEqualTo(10);
        assertThat(result.path("errors").isEmpty()).isTrue();
    }

    @Test
    @DisplayName("HU109: en una planilla los errores no traen nombre de pregunta: la fila alcanza")
    void aSpreadsheetErrorHasNoQuestionName() throws Exception {
        final JsonNode result = upload("type,statement\nCONVERSATION,Que opinas?\n".getBytes(StandardCharsets.UTF_8),
                "preguntas.csv");

        assertThat(result.path("errors").get(0).path("question_name").isNull()).isTrue();
    }

    @Test
    @DisplayName("HU109-CA6 / escenario 6: un alumno no puede importar un archivo de Moodle (403) y no se crea nada")
    void aStudentCannotImportAMoodleFile() throws Exception {
        mvc.perform(file(Files.readAllBytes(GIFT_EXAMPLE), "preguntas.gift")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "4a1f3c2e-9b7d-4e1a-8c55-1a2b3c4d5e02")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU109-CA6 / escenario 6: sin la identidad del gateway responde 401 y no se crea nada")
    void withoutIdentityItIsUnauthorized() throws Exception {
        mvc.perform(file(Files.readAllBytes(XML_EXAMPLE), "preguntas.xml")).andExpect(status().isUnauthorized());
        assertThat(items.count()).isZero();
    }

    private JsonNode upload(final byte[] content, final String name) throws Exception {
        return mapper.readTree(mvc.perform(asTeacher(file(content, name)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static MockMultipartHttpServletRequestBuilder file(final byte[] content, final String name) {
        return multipart(URL).file(new MockMultipartFile("file", name, null, content));
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request) {
        return (MockMultipartHttpServletRequestBuilder) request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
