package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.impl.XlsxTestFiles;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU108 - Importar un XLSX por HTTP (#8208, #8213): los escenarios de la HU con un libro de Excel, sobre el mismo
 * endpoint y la misma importacion que el CSV. Lo comun a los dos formatos ya lo prueba
 * {@link ItemFileImportIntegrationTest}; aca va lo que cambia con el formato.
 */
@SpringBootTest
class ItemFileImportXlsxIntegrationTest {

    /** HU111: el curso del banco; la pertenencia del profesor la resuelve el guard, simulado. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000108");

    private static final String URL = "/api/theoretical-challenge/items/imports";
    private static final String TEACHER = "4a1f3c2e-9b7d-4e1a-8c55-1a2b3c4d5e03";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final List<String> HEADER = List.of("type", "statement", "option_1", "option_2", "option_3",
            "option_4", "correct_option", "correct_value", "accepted_answers", "numeric_answer", "tolerance",
            "instructions");

    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private ItemRepository items;
    @Autowired
    private ItemAuditRepository audits;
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
    @DisplayName("HU108-escenario 1 / CA2: un XLSX con 20 preguntas validas de los 5 tipos crea las 20, con version 1 y auditoria")
    void twentyValidQuestionsAreImportedFromAnXlsx() throws Exception {
        final JsonNode result = importXlsx(XlsxTestFiles.of(sheet(questions(20))));

        assertThat(result.path("processed_count").asInt()).isEqualTo(20);
        assertThat(result.path("added_count").asInt()).isEqualTo(20);
        assertThat(result.path("rejected_count").asInt()).isZero();
        assertThat(items.count()).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE version_number = 1",
                Long.class)).isEqualTo(20);
        assertThat(audits.count()).isEqualTo(20);
    }

    @Test
    @DisplayName("HU108-escenario 2 / CA3: en un XLSX de 30 preguntas, la fila 12 con una opcion correcta que no existe "
            + "se informa con su columna y se crean las otras 29")
    void aRowWithACorrectOptionThatDoesNotExistIsReported() throws Exception {
        final List<List<Object>> questions = questions(30);
        // La fila 12 de Excel es la pregunta 11: el encabezado es la fila 1.
        questions.set(10, row("MULTIPLE_CHOICE", "Opcion inexistente", "A", "B", "C", "D", 9));

        final JsonNode result = importXlsx(XlsxTestFiles.of(sheet(questions)));

        assertThat(result.path("added_count").asInt()).isEqualTo(29);
        assertThat(result.path("rejected_count").asInt()).isEqualTo(1);
        final JsonNode error = result.path("errors").get(0);
        assertThat(error.path("row_number").asLong()).isEqualTo(12);
        assertThat(error.path("field").asString("")).isEqualTo("correct_option");
        assertThat(error.path("params").path("rule").asString(""))
                .isEqualTo("item.criterion.multiple_choice.correct_index_out_of_range");
        assertThat(items.count()).isEqualTo(29);
    }

    @Test
    @DisplayName("HU108-escenario 3 / CA4: las preguntas importadas antes por CSV no se repiten al subirlas en un XLSX")
    void questionsImportedFromACsvAreDuplicatesInAnXlsx() throws Exception {
        final String csv = "type,statement,numeric_answer,tolerance\nNUMERIC,Pi,3.142,0.001\nNUMERIC,Un km,1000,0\n";
        final JsonNode first = read(mvc.perform(asTeacher(file(csv.getBytes(StandardCharsets.UTF_8), "preguntas.csv",
                "text/csv"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        final JsonNode again = importXlsx(XlsxTestFiles.of(List.of("type", "statement", "numeric_answer", "tolerance"),
                row("NUMERIC", "Pi", 3.142, 0.001), row("NUMERIC", "Un km", 1000, 0),
                row("NUMERIC", "Nueva", 2, 0)));

        assertThat(again.path("added_count").asInt()).isEqualTo(1);
        assertThat(again.path("duplicate_count").asInt()).isEqualTo(2);
        assertThat(again.path("duplicates").get(0).path("item_id").asLong())
                .isEqualTo(first.path("added").get(0).path("item_id").asLong());
        assertThat(items.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("HU108-escenario 5: un numero escrito como texto que es mil en espanol y uno en ingles se informa, no se adivina")
    void anAmbiguousNumberWrittenAsTextIsReported() throws Exception {
        final JsonNode result = importXlsx(XlsxTestFiles.of(List.of("type", "statement", "numeric_answer", "tolerance"),
                row("NUMERIC", "Metros en un km", "1.000", 0), row("NUMERIC", "Pi", "3,142", "0,001"),
                row("NUMERIC", "Medio", "0,5", 0)));

        // 0,5 solo se lee en espanol; 1.000, 3,142 y 0,001 se leen distinto en cada idioma.
        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        assertThat(result.path("rejected_count").asInt()).isEqualTo(2);
        assertThat(result.path("errors")).extracting(error -> error.path("row_number").asLong() + " "
                        + error.path("field").asString("") + " " + error.path("params").path("rule").asString(""))
                .containsExactly("2 numeric_answer item_import.number.ambiguous",
                        "3 numeric_answer item_import.number.ambiguous", "3 tolerance item_import.number.ambiguous");
        assertThat(result.path("errors").get(0).path("code").asString("")).isEqualTo("VALIDATION_INVALID_VALUE");
    }

    @Test
    @DisplayName("HU108-CA5: un zip bomb disfrazado de XLSX se rechaza entero con 400 y no se importa nada")
    void aZipBombIsRejectedOverHttp() throws Exception {
        final byte[] bomb = XlsxTestFiles.withBomb(XlsxTestFiles.of(sheet(questions(1))), 4 * 1024 * 1024);

        mvc.perform(asTeacher(file(bomb, "preguntas.xlsx", XLSX)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.file.malformed"));
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU108-CA5: un XLSX con mas preguntas que el maximo se rechaza entero")
    void anXlsxWithMoreQuestionsThanTheMaximumIsRejected() throws Exception {
        mvc.perform(asTeacher(file(XlsxTestFiles.of(sheet(questions(201))), "preguntas.xlsx", XLSX)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.too_many_rows; max: 200"));
        assertThat(items.count()).isZero();
    }

    /**
     * Preguntas validas de los cinco tipos, distintas entre si.
     *
     * @param count cuantas
     * @return las filas, sin el encabezado
     */
    private static List<List<Object>> questions(final int count) {
        final List<List<Object>> rows = new ArrayList<>();
        for (int index = 1; index <= count; index++) {
            rows.add(switch (index % 5) {
                case 0 -> row("MULTIPLE_CHOICE", "Opcion " + index, "A", "B", "C", "D", 2);
                case 1 -> row("TRUE_FALSE", "Verdadero " + index, null, null, null, null, null, index % 2 == 0);
                case 2 -> row("SHORT_ANSWER", "Corta " + index, null, null, null, null, null, null, "uno|dos");
                case 3 -> row("NUMERIC", "Numerica " + index, null, null, null, null, null, null, null, index, 0.5);
                default -> row("OPEN_ANSWER", "Abierta " + index, null, null, null, null, null, null, null, null, null,
                        "Justifica");
            });
        }
        return rows;
    }

    private static List<?>[] sheet(final List<List<Object>> questions) {
        final List<List<?>> rows = new ArrayList<>();
        rows.add(HEADER);
        rows.addAll(questions);
        return rows.toArray(List<?>[]::new);
    }

    private static List<Object> row(final Object... values) {
        return Arrays.asList(values);
    }

    private JsonNode importXlsx(final byte[] xlsx) throws Exception {
        return read(mvc.perform(asTeacher(file(xlsx, "preguntas.xlsx", XLSX)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode read(final String body) {
        return mapper.readTree(body);
    }

    private static MockMultipartHttpServletRequestBuilder file(final byte[] content, final String name,
                                                               final String type) {
        return multipart(URL).file(new MockMultipartFile("file", name, type, content));
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request) {
        return (MockMultipartHttpServletRequestBuilder) request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
