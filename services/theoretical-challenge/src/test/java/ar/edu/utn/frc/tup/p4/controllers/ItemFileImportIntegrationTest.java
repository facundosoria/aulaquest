package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU93 (spike) - La prueba de concepto de importar preguntas al banco desde un CSV, por HTTP y con
 * beans reales sobre H2. Cada escenario del spike tiene su test.
 *
 * <p>El alta de cada fila es la de HU84: la carrera de dos importaciones simultaneas de la misma
 * pregunta depende del indice parcial de PostgreSQL y ya la prueba {@code ItemImportPostgresTest}.</p>
 */
@SpringBootTest
class ItemFileImportIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String URL = ITEMS + "/imports";
    private static final String TEACHER = "12439588-45f4-56a3-809e-f2e12246ac0b";
    private static final String OTHER_TEACHER = "d2198271-26e5-54d5-87fb-c922c7bae4de";
    private static final String HEADER = "type,statement,option_1,option_2,option_3,option_4,correct_option,"
            + "correct_value,accepted_answers,numeric_answer,tolerance,instructions";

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
    @DisplayName("HU93 escenario 1 / CA2: 10 preguntas con 2 ya importadas crean 8 e informan cuales 2 estaban")
    void tenQuestionsWithTwoAlreadyImportedCreateEight() throws Exception {
        final List<String> questions = tenQuestions();
        final JsonNode first = read(importCsv(TEACHER, csv(questions.subList(0, 2))));
        final long firstId = first.path("added").get(0).path("item_id").asLong();
        final long secondId = first.path("added").get(1).path("item_id").asLong();

        final JsonNode result = read(importCsv(TEACHER, csv(questions)));

        assertThat(result.path("processed_count").asInt()).isEqualTo(10);
        assertThat(result.path("added_count").asInt()).isEqualTo(8);
        assertThat(result.path("duplicate_count").asInt()).isEqualTo(2);
        assertThat(result.path("rejected_count").asLong()).isZero();
        assertThat(result.path("duplicates").get(0).path("row_number").asLong()).isEqualTo(2);
        assertThat(result.path("duplicates").get(0).path("item_id").asLong()).isEqualTo(firstId);
        assertThat(result.path("duplicates").get(1).path("row_number").asLong()).isEqualTo(3);
        assertThat(result.path("duplicates").get(1).path("item_id").asLong()).isEqualTo(secondId);
        assertThat(items.count()).isEqualTo(10);
    }

    @Test
    @DisplayName("HU93 CA2: subir el mismo archivo otra vez no crea nada nuevo")
    void reimportingTheSameFileCreatesNothing() throws Exception {
        final String file = csv(tenQuestions());
        read(importCsv(TEACHER, file));

        final JsonNode again = read(importCsv(TEACHER, file));

        assertThat(again.path("added_count").asInt()).isZero();
        assertThat(again.path("duplicate_count").asInt()).isEqualTo(10);
        assertThat(items.count()).isEqualTo(10);
    }

    @Test
    @DisplayName("HU93: la misma pregunta de otro profesor es otra pregunta en su propio banco")
    void anotherTeacherGetsItsOwnQuestions() throws Exception {
        final String file = csv(tenQuestions().subList(0, 1));
        read(importCsv(TEACHER, file));

        final JsonNode other = read(importCsv(OTHER_TEACHER, file));

        assertThat(other.path("added_count").asInt()).isEqualTo(1);
        assertThat(items.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("HU93 escenario 2 / CA3: una fila invalida se informa con fila y motivo y las demas se importan")
    void anInvalidRowIsReportedAndTheOthersAreImported() throws Exception {
        final List<String> rows = new ArrayList<>(tenQuestions().subList(0, 3));
        rows.add(1, "MULTIPLE_CHOICE,Que es una pila?,FIFO,LIFO,,,9,,,,,");

        final JsonNode result = read(importCsv(TEACHER, csv(rows)));

        assertThat(result.path("added_count").asInt()).isEqualTo(3);
        assertThat(result.path("rejected_count").asLong()).isEqualTo(1);
        final JsonNode error = result.path("errors").get(0);
        assertThat(error.path("row_number").asLong()).isEqualTo(3);
        assertThat(error.path("field").asString("")).isEqualTo("correct_option");
        assertThat(error.path("code").asString("")).isEqualTo("VALIDATION_OUT_OF_RANGE");
        assertThat(error.path("params").path("rule").asString(""))
                .isEqualTo("item.criterion.multiple_choice.correct_index_out_of_range");
        assertThat(items.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("HU93 escenario 3: una fila de un tipo diferido se rechaza como en HU13 y no frena las demas")
    void aDeferredTypeRowIsRejectedAsInHu13() throws Exception {
        final List<String> rows = new ArrayList<>(tenQuestions().subList(0, 1));
        rows.add("CONVERSATION,Que opinas del patron adaptador?,,,,,,,,,,");

        final JsonNode result = read(importCsv(TEACHER, csv(rows)));

        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        final JsonNode error = result.path("errors").get(0);
        assertThat(error.path("row_number").asLong()).isEqualTo(3);
        assertThat(error.path("field").asString("")).isEqualTo("type");
        assertThat(error.path("params").path("rule").asString("")).isEqualTo("item.type.deferred");
    }

    @Test
    @DisplayName("HU93: el CSV por defecto de Excel en Windows (Windows-1252) responde 400 y no importa nada")
    void aWindows1252ExcelCsvIsRejectedWithItsReason() throws Exception {
        final byte[] excel = "type;statement;correct_value\nTRUE_FALSE;¿Cuál es la capital de Perú? Lima;true\n"
                .getBytes(Charset.forName("windows-1252"));
        final MockMultipartHttpServletRequestBuilder upload = multipart(URL)
                .file(new MockMultipartFile("file", "preguntas.csv", "text/csv", excel));

        mvc.perform(asTeacher(upload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.file.encoding"));
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU93: un CSV de Excel en espanol (BOM, ';' y coma decimal) se importa igual")
    void aSpanishExcelCsvIsImported() throws Exception {
        final String file = "﻿type;statement;numeric_answer;tolerance\n"
                + "NUMERIC;Valor de pi;3,14;0,01\n";

        final JsonNode result = read(importCsv(TEACHER, file));

        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        assertThat(result.path("errors").isEmpty()).isTrue();
    }

    @Test
    @DisplayName("HU93: las filas vacias no cuentan y no corren el numero de las siguientes")
    void blankRowsAreSkippedKeepingRowNumbers() throws Exception {
        final String file = "type,statement,correct_value\n\nTRUE_FALSE,HTTP usa TCP,maybe\n";

        final JsonNode result = read(importCsv(TEACHER, file));

        assertThat(result.path("processed_count").asInt()).isEqualTo(1);
        assertThat(result.path("errors").get(0).path("row_number").asLong()).isEqualTo(3);
    }

    @Test
    @DisplayName("Consigna opcional: una abierta sin consigna se importa; el enunciado hace de consigna")
    void anOpenAnswerWithoutInstructionsIsImported() throws Exception {
        final JsonNode result = read(importCsv(TEACHER, csv(List.of("OPEN_ANSWER,Explica la herencia,,,,,,,,,,"))));

        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        assertThat(result.path("errors").isEmpty()).isTrue();
    }

    @Test
    @DisplayName("HU34: cada pregunta importada deja su fila de auditoria")
    void everyImportedQuestionIsAudited() throws Exception {
        read(importCsv(TEACHER, csv(tenQuestions().subList(0, 3))));

        assertThat(audits.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("HU93: un archivo sin la columna type se rechaza entero con 400")
    void aFileWithoutTheTypeColumnIsRejected() throws Exception {
        mvc.perform(asTeacher(upload("statement\nUna pregunta\n", "preguntas.csv")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.header.missing; columns: type"));
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU93: una columna que no existe se rechaza: el dato se perderia en silencio")
    void anUnknownColumnIsRejected() throws Exception {
        mvc.perform(asTeacher(upload("type,statement,enunciado\nTRUE_FALSE,P,x\n", "preguntas.csv")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.header.unknown; columns: enunciado"));
    }

    @Test
    @DisplayName("HU108-escenario 4 / HU109: un PDF se rechaza con 400 nombrando los formatos admitidos, los de cada lector")
    void aFileThatIsNotCsvIsRejected() throws Exception {
        mvc.perform(asTeacher(upload("%PDF-1.7\n", "preguntas.pdf")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.format.unsupported; allowed: csv, gift, json, txt, xlsx, xml"));
    }

    @Test
    @DisplayName("HU93: un archivo vacio se rechaza con 400")
    void anEmptyFileIsRejected() throws Exception {
        mvc.perform(asTeacher(upload("", "preguntas.csv")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.file.empty"));
    }

    @Test
    @DisplayName("HU18: un alumno no puede importar preguntas (403)")
    void aStudentCannotImport() throws Exception {
        mvc.perform(upload(csv(tenQuestions().subList(0, 1)), "preguntas.csv")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "c565dd07-fece-51a0-b739-eacec2dd4a26")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU18: sin identidad del gateway responde 401")
    void withoutIdentityItIsUnauthorized() throws Exception {
        mvc.perform(upload(csv(tenQuestions().subList(0, 1)), "preguntas.csv"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{1} en {2}")
    @MethodSource("rowsThatBreakAnAltaRule")
    @DisplayName("HU93 CA3: cada regla del alta manual se informa con la columna del CSV y su codigo compartido")
    void everyAltaRuleIsReportedWithItsCsvColumn(final String row, final String rule, final String field,
                                                 final String code) throws Exception {
        final JsonNode result = read(importCsv(TEACHER, csv(List.of(row))));

        assertThat(result.path("added_count").asInt()).isZero();
        final JsonNode error = result.path("errors").get(0);
        assertThat(error.path("row_number").asLong()).isEqualTo(2);
        assertThat(error.path("field").asString("")).isEqualTo(field);
        assertThat(error.path("code").asString("")).isEqualTo(code);
        assertThat(error.path("params").path("rule").asString("")).isEqualTo(rule);
        assertThat(items.count()).isZero();
    }

    /** Una fila por regla del alta, con la regla, la columna y el codigo compartido esperados. */
    private static Stream<Arguments> rowsThatBreakAnAltaRule() {
        return Stream.of(
                Arguments.of("TRUE_FALSE,,,,,,,true,,,,", "item.statement.required", "statement",
                        "VALIDATION_REQUIRED"),
                Arguments.of("MULTIPLE_CHOICE,P,Solo una,,,,1,,,,,", "item.payload.multiple_choice.options_min_size",
                        "options", "VALIDATION_TOO_SHORT"),
                Arguments.of("MULTIPLE_CHOICE,P,A,A,,,1,,,,,", "item.payload.multiple_choice.options_duplicated",
                        "options", "VALIDATION_DUPLICATE"),
                Arguments.of("MULTIPLE_CHOICE,P,A,B,,,,,,,,", "item.criterion.multiple_choice.correct_index_required",
                        "correct_option", "VALIDATION_REQUIRED"),
                Arguments.of("TRUE_FALSE,P,,,,,,,,,,", "item.criterion.true_false.correct_value_required",
                        "correct_value", "VALIDATION_REQUIRED"),
                Arguments.of("SHORT_ANSWER,P,,,,,,,| |,,,", "item.criterion.short_answer.answers_min_size",
                        "accepted_answers", "VALIDATION_TOO_SHORT"),
                Arguments.of("NUMERIC,P,,,,,,,,,1,", "item.criterion.numeric.expected_value_required",
                        "numeric_answer", "VALIDATION_REQUIRED"),
                Arguments.of("NUMERIC,P,,,,,,,,4,-1,", "item.criterion.numeric.tolerance_negative",
                        "tolerance", "VALIDATION_OUT_OF_RANGE"),
                Arguments.of("OPEN_ANSWER,,,,,,,,,,,", "item.statement.required", "statement", "VALIDATION_REQUIRED"));
    }

    @Test
    @DisplayName("HU93: la misma pregunta dos veces en el archivo se crea una sola vez")
    void theSameQuestionTwiceInTheFileIsCreatedOnce() throws Exception {
        final String question = tenQuestions().get(1);

        final JsonNode result = read(importCsv(TEACHER, csv(List.of(question, question))));

        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        assertThat(result.path("duplicate_count").asInt()).isEqualTo(1);
        assertThat(result.path("duplicates").get(0).path("row_number").asLong()).isEqualTo(3);
        assertThat(result.path("duplicates").get(0).path("item_id").asLong())
                .isEqualTo(result.path("added").get(0).path("item_id").asLong());
        assertThat(items.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU93: los contadores cierran: leidas = creadas + existentes + rechazadas")
    void theCountersAddUp() throws Exception {
        final List<String> questions = tenQuestions();
        read(importCsv(TEACHER, csv(questions.subList(0, 3))));
        final List<String> rows = new ArrayList<>(questions.subList(0, 6));
        rows.add("TRUE_FALSE,P,,,,,,quizas,,,,");
        rows.add("CLOZE,Completa,,,,,,,,,,");

        final JsonNode result = read(importCsv(TEACHER, csv(rows)));

        assertThat(result.path("processed_count").asInt()).isEqualTo(8);
        assertThat(result.path("added_count").asInt()).isEqualTo(3);
        assertThat(result.path("duplicate_count").asInt()).isEqualTo(3);
        assertThat(result.path("rejected_count").asLong()).isEqualTo(2);
        assertThat(result.path("added").size() + result.path("duplicates").size() + result.path("errors").size())
                .isEqualTo(8);
    }

    @Test
    @DisplayName("HU93: un archivo mas grande que el tope propio (1 MB) se rechaza con su motivo, sin importar nada")
    void aFileLargerThanTheLimitIsRejected() throws Exception {
        final String big = HEADER + "\n" + "x".repeat(1024 * 1024 + 1);

        mvc.perform(asTeacher(upload(big, "preguntas.csv")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.file.too_large; max_bytes: 1048576"));
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU93: un pedido sin el campo file responde 400 nombrando el campo")
    void aRequestWithoutTheFilePartIsRejected() throws Exception {
        // Mismo contrato que un parametro o un header faltante: VALIDATION_REQUIRED con el campo en errors[].
        mvc.perform(asTeacher(multipart(URL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: es obligatorio"))
                .andExpect(jsonPath("$.errors[0].field").value("file"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    @DisplayName("HU93: 1.000 en un Excel en espanol se guarda como mil, no como uno (revision del PR #101)")
    void aThousandInSpanishExcelIsStoredAsAThousand() throws Exception {
        final String file = "type;statement;numeric_answer;tolerance\nNUMERIC;Cuantos metros tiene un km?;1.000;0\n";

        final JsonNode result = read(importCsv(TEACHER, file));

        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        final long itemId = result.path("added").get(0).path("item_id").asLong();
        final JsonNode item = read(mvc.perform(itemOfTeacher(itemId)).andExpect(status().isOk()).andReturn());
        assertThat(item.path("criterion").path("expected_value").decimalValue()).isEqualByComparingTo("1000");
    }

    @Test
    @DisplayName("HU108 (#8212): una pregunta importada desde un archivo se presenta como FILE y no como generada por IA")
    void aQuestionFromAFileIsPresentedAsFile() throws Exception {
        final JsonNode result = read(importCsv(TEACHER, csv(tenQuestions().subList(0, 1))));

        final long itemId = result.path("added").get(0).path("item_id").asLong();
        final JsonNode item = read(mvc.perform(itemOfTeacher(itemId)).andExpect(status().isOk()).andReturn());
        assertThat(item.path("origin").path("source").asString("")).isEqualTo("FILE");
        assertThat(jdbc.queryForObject("SELECT origin_source FROM teoricos.items WHERE id = ?", String.class, itemId))
                .isEqualTo("FILE");
    }

    @Test
    @DisplayName("HU93: en un Excel en espanol un decimal con punto se informa con su columna y no se importa")
    void aDecimalPointInSpanishExcelIsReported() throws Exception {
        final String file = "type;statement;numeric_answer;tolerance\nNUMERIC;Valor de pi;3.14;0\n";

        final JsonNode result = read(importCsv(TEACHER, file));

        assertThat(result.path("added_count").asInt()).isZero();
        final JsonNode error = result.path("errors").get(0);
        assertThat(error.path("field").asString("")).isEqualTo("numeric_answer");
        assertThat(error.path("params").path("rule").asString("")).isEqualTo("item_import.number.invalid");
        assertThat(items.count()).isZero();
    }

    @Test
    @DisplayName("HU93: el nombre del archivo se compara sin distinguir mayusculas (.CSV de Windows)")
    void theExtensionIsCaseInsensitive() throws Exception {
        final MvcResult result = mvc.perform(asTeacher(upload(csv(tenQuestions().subList(0, 1)), "PREGUNTAS.CSV")))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(read(result).path("added_count").asInt()).isEqualTo(1);
    }

    /** Diez preguntas validas de los cinco tipos, en el orden del encabezado. */
    private static List<String> tenQuestions() {
        return List.of(
                "MULTIPLE_CHOICE,Que estructura es LIFO?,Cola,Pila,Arbol,Grafo,2,,,,,",
                "TRUE_FALSE,HTTP usa TCP,,,,,,true,,,,",
                "SHORT_ANSWER,Capital de Francia,,,,,,,Paris|paris,,,",
                "NUMERIC,Cuanto es 2 + 2,,,,,,,,4,0,",
                "OPEN_ANSWER,Explica la herencia,,,,,,,,,,Con un ejemplo",
                "MULTIPLE_CHOICE,Que puerto usa HTTPS?,80,443,21,22,2,,,,,",
                "TRUE_FALSE,UDP garantiza el orden,,,,,,false,,,,",
                "SHORT_ANSWER,Sigla del lenguaje de consultas,,,,,,,SQL,,,",
                "NUMERIC,Cuantos bits tiene un byte,,,,,,,,8,0,",
                "OPEN_ANSWER,Compara REST y GraphQL,,,,,,,,,,Dos ventajas de cada uno");
    }

    private static String csv(final List<String> rows) {
        return HEADER + "\n" + String.join("\n", rows) + "\n";
    }

    private MvcResult importCsv(final String teacher, final String file) throws Exception {
        return mvc.perform(asTeacher(upload(file, "preguntas.csv"), teacher))
                .andExpect(status().isOk())
                .andReturn();
    }

    private JsonNode read(final MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static MockMultipartHttpServletRequestBuilder upload(final String content, final String name) {
        return multipart(URL).file(new MockMultipartFile("file", name, "text/csv",
                content.getBytes(StandardCharsets.UTF_8)));
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request) {
        return asTeacher(request, TEACHER);
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request,
                                                                    final String teacher) {
        return (MockMultipartHttpServletRequestBuilder) request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    /** El detalle de una pregunta del banco, como lo pide el profesor que la importo. */
    private static MockHttpServletRequestBuilder itemOfTeacher(final long itemId) {
        return get(ITEMS + "/" + itemId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
