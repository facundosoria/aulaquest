package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU108-CA1 - La plantilla descargable en CSV y en XLSX (#8206): cada una se descarga por HTTP y se importa sin
 * cambios por el mismo endpoint, una pregunta por tipo. Asi la plantilla publicada nunca queda desactualizada
 * respecto del codigo.
 */
@SpringBootTest
class ItemImportTemplateIntegrationTest {

    /** HU111: el curso del banco al que se importa la plantilla; el guard esta simulado. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000208");

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String TEMPLATE = ITEMS + "/imports/template";
    private static final String TEACHER = "4a1f3c2e-9b7d-4e1a-8c55-1a2b3c4d5e04";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @ParameterizedTest(name = "[{0}]")
    @CsvSource({"csv,text/csv,7", "xlsx," + XLSX + ",7", "json,application/json,14", "xml,application/xml,7",
            "gift,text/plain,6"})
    @DisplayName("HU108-CA1: la plantilla descargada se importa sin cambios, una pregunta por tipo que admite el formato")
    void theDownloadedTemplateImportsCleanly(final String format, final String contentType, final int questions)
            throws Exception {
        final MvcResult download = mvc.perform(asProfessor(get(TEMPLATE).param("format", format)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"plantilla-importacion-preguntas." + format + "\""))
                .andReturn();
        assertThat(download.getResponse().getContentType()).startsWith(contentType);

        final JsonNode result = importFile(download.getResponse().getContentAsByteArray(),
                "plantilla-importacion-preguntas." + format);

        assertThat(result.path("added_count").asInt()).isEqualTo(questions);
        assertThat(result.path("errors").isEmpty()).isTrue();
        final List<String> types = new ArrayList<>(List.of("MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_ANSWER", "NUMERIC",
                "OPEN_ANSWER", "MATCHING", "ORDERING"));
        if ("gift".equals(format)) {
            types.remove("ORDERING");
        }
        if ("json".equals(format)) {
            types.addAll(List.of("CLOZE", "CALCULATED", "CALCULATED_SIMPLE", "CALCULATED_MULTIPLE_CHOICE", "MISSING_WORD",
                    "DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"));
        }
        assertThat(jdbc.queryForList("SELECT DISTINCT v.type FROM teoricos.item_versions v", String.class))
                .containsExactlyInAnyOrderElementsOf(types);
    }

    @Test
    @DisplayName("HU108-CA1: el CSV lleva el BOM de UTF-8, para que Excel lo abra con las tildes bien")
    void theCsvTemplateCarriesTheUtf8Bom() throws Exception {
        final byte[] csv = mvc.perform(asProfessor(get(TEMPLATE).param("format", "csv")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        assertThat(csv).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        assertThat(new String(csv, StandardCharsets.UTF_8)).contains("¿Qué estructura de datos sigue la política LIFO?");
    }

    @Test
    @DisplayName("HU108-CA1: sin formato, la plantilla es el CSV")
    void withoutFormatTheTemplateIsTheCsv() throws Exception {
        mvc.perform(asProfessor(get(TEMPLATE)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"plantilla-importacion-preguntas.csv\""));
    }

    @Test
    @DisplayName("HU108: un formato que no se ofrece responde 400 con los formatos admitidos, en el contrato de errores")
    void anUnsupportedFormatIsRejected() throws Exception {
        mvc.perform(asProfessor(get(TEMPLATE).param("format", "pdf")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("format: item_import.format.unsupported; allowed: csv, gift, json, xlsx, xml"));
    }

    @Test
    @DisplayName("HU108-CA6 / HU18-CA3: un alumno no puede descargar la plantilla (403)")
    void aStudentCannotDownloadTheTemplate() throws Exception {
        mvc.perform(get(TEMPLATE)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "4a1f3c2e-9b7d-4e1a-8c55-1a2b3c4d5e05")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU108-CA6: sin la identidad del gateway responde 401")
    void withoutIdentityItIsUnauthorized() throws Exception {
        mvc.perform(get(TEMPLATE)).andExpect(status().isUnauthorized());
    }

    private JsonNode importFile(final byte[] content, final String name) throws Exception {
        final String body = mvc.perform(multipart(ITEMS + "/imports")
                        .file(new MockMultipartFile("file", name, null, content))
                        .param("cohortId", COURSE.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(body);
    }

    private static MockHttpServletRequestBuilder asProfessor(final MockHttpServletRequestBuilder request) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
