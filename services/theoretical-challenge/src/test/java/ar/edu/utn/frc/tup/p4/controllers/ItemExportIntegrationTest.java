package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryLinkEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryLinkRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import ar.edu.utn.frc.tup.p4.services.impl.CsvItemFileReader;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HU114 CA1/CA4 y escenarios BDD 1-3: permisos HTTP, filtros y seleccion real sobre H2. */
@SpringBootTest
@Transactional
class ItemExportIntegrationTest {
    @Test
    @DisplayName("BAN-01 HU114 - descartar cursos revocados antes del limite y verificar pertenencia por curso")
    void revokedCoursesAreFilteredBeforeLimit() throws Exception {
        when(courses.membershipOf(TestOrganizations.PRIMARY, OTHER_COURSE, UUID.fromString(TEACHER)))
                .thenReturn(Optional.empty());
        for (int index = 0; index < 202; index++) {
            save(TEACHER, OTHER_COURSE, "Revocada " + index);
        }
        final ItemEntity allowed = save(TEACHER, COURSE, "Visible");
        teaches(COURSE);
        mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].item_id").value(allowed.getId()));
        verify(courses).membershipOf(TestOrganizations.PRIMARY, OTHER_COURSE, UUID.fromString(TEACHER));
        verify(courses).membershipOf(TestOrganizations.PRIMARY, COURSE, UUID.fromString(TEACHER));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("BAN-04 HU123 - respaldo JSON conserva ai_correction de extremo a extremo")
    void jsonRoundTripPreservesAiCorrection(final boolean enabled) throws Exception {
        final ItemEntity original = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        original.addVersion("Abierta " + enabled, ItemType.OPEN_ANSWER, "{}", "{}", NOW, enabled);
        items.saveAndFlush(original);
        when(courses.membershipOf(TestOrganizations.PRIMARY, OTHER_COURSE, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(OTHER_COURSE, CohortRole.PROFESSOR, true, true)));
        final byte[] backup = mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].ai_correction").value(enabled))
                .andReturn().getResponse().getContentAsByteArray();
        final var file = new MockMultipartFile("file", "banco.json", "application/json", backup);
        final byte[] response = mvc.perform(as(multipart("/api/theoretical-challenge/items/imports").file(file)
                        .param("cohortId", OTHER_COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.added_count").value(1))
                .andReturn().getResponse().getContentAsByteArray();
        final long imported = mapper.readTree(response).path("added").get(0).path("item_id").asLong();
        assertThat(items.findById(imported).orElseThrow().getLatestVersion().isAiCorrection()).isEqualTo(enabled);
    }
    private static final String URL = "/api/theoretical-challenge/items/export";
    private static final String TEACHER = "11111111-1111-1111-1111-000000000114";
    private static final String OTHER = "22222222-2222-2222-2222-000000000114";
    private static final UUID COURSE = UUID.fromString("aaaaaaaa-1111-1111-1111-000000000114");
    private static final UUID OTHER_COURSE = UUID.fromString("bbbbbbbb-1111-1111-1111-000000000114");
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    /** El largo maximo de una celda de Excel (y de POI): un texto mas largo no se puede escribir. */
    private static final int XLSX_MAX_CELL_LENGTH = 32_767;

    @Autowired private WebApplicationContext context;
    @Autowired private ItemRepository items;
    @Autowired private ItemCategoryRepository categories;
    @Autowired private ItemCategoryLinkRepository links;
    @Autowired private ObjectMapper mapper;
    @Autowired private ItemFileImportService imports;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private G02Port courses;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(courses.membershipOf(any(), any(), any())).thenAnswer(call -> Optional.of(
                new CohortMembership(call.getArgument(1), CohortRole.PROFESSOR_READ_ONLY, true, false)));
    }

    @Test
    @DisplayName("HU114 CA1 BDD1 - quince preguntas activas salen en CSV con nombre canonico y cabeceras")
    void fifteenQuestionsDownloadAsCsv() throws Exception {
        for (int index = 0; index < 15; index++) {
            save(TEACHER, COURSE, "Pregunta " + index);
        }
        save(OTHER, OTHER_COURSE, "Ajena");
        final var response = mvc.perform(as(get(URL).param("format", "csv"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse();
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .matches("attachment; filename=\"bank_items_export_\\d{8}T\\d{9}Z\\.csv\"");
        assertThat(new CsvItemFileReader().read(response.getContentAsByteArray())).hasSize(15);
        verify(courses).membershipOf(TestOrganizations.PRIMARY, COURSE, UUID.fromString(TEACHER));
    }

    @Test
    @DisplayName("HU114 CA4 BDD2 - categoria, cohorte y tipo se combinan sobre la version vigente")
    void filtersCombine() throws Exception {
        final ItemCategoryEntity java = categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, TEACHER, "Java HU114",
                NOW));
        final ItemEntity selected = save(TEACHER, COURSE, "Java vigente");
        final ItemEntity otherCourse = save(TEACHER, OTHER_COURSE, "Java otro curso");
        save(TEACHER, COURSE, "Sin categoria");
        links.saveAndFlush(new ItemCategoryLinkEntity(selected.getId(), java.getId(), NOW));
        links.saveAndFlush(new ItemCategoryLinkEntity(otherCourse.getId(), java.getId(), NOW));
        teaches(COURSE);
        mvc.perform(as(get(URL).param("format", "json").param("categoryId", java.getId().toString())
                        .param("cohortId", COURSE.toString()).param("type", "TRUE_FALSE"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].item_id").value(selected.getId()));
    }

    @Test
    @DisplayName("HU114 JSON - no redondea decimales de payload ni criterion al pasar por Jackson")
    void jsonPreservesDecimalPrecision() throws Exception {
        final String number = "0.12345678901234567890123456789";
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        item.addVersion("Precision", ItemType.NUMERIC, "{}", "{\"expected_value\":" + number + ",\"tolerance\":0}", NOW);
        items.saveAndFlush(item);
        final var response = mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentAsString()).contains(number);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("HU114 CA2 - CSV descargado se reimporta con el servicio existente y repetirlo no duplica preguntas")
    void downloadedCsvCanBeImportedWithoutChangingTheImporter() throws Exception {
        final String source = "33333333-3333-3333-3333-000000000114";
        final String target = "44444444-4444-4444-4444-000000000114";
        try {
            save(source, COURSE, "Verdadero con tildes y comas, sí");
            final ItemEntity numeric = new ItemEntity(TestOrganizations.PRIMARY, source, NOW);
            numeric.addVersion("Un número", ItemType.NUMERIC, "{}", "{\"expected_value\":1234.56,\"tolerance\":0.125}", NOW);
            items.saveAndFlush(numeric);
            final ItemEntity choice = new ItemEntity(TestOrganizations.PRIMARY, source, NOW);
            choice.addVersion("Una opción", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"Sí\",\"No\"]}",
                    "{\"correct_index\":1}", NOW);
            items.saveAndFlush(choice);
            final ItemEntity shortAnswer = new ItemEntity(TestOrganizations.PRIMARY, source, NOW);
            shortAnswer.addVersion("Una respuesta", ItemType.SHORT_ANSWER, "{}", "{\"answers\":[\"Java\",\"JVM\"]}", NOW);
            items.saveAndFlush(shortAnswer);
            final ItemEntity open = new ItemEntity(TestOrganizations.PRIMARY, source, NOW);
            open.addVersion("Una explicación", ItemType.OPEN_ANSWER, "{\"instructions\":\"Con ejemplos\"}", "{}", NOW);
            items.saveAndFlush(open);

            final byte[] file = mvc.perform(as(get(URL).param("format", "csv"), source, "PROFESSOR"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            final var first = imports.importFile(TestOrganizations.PRIMARY, "export.csv", file, target, COURSE);
            assertThat(first.problems()).isEmpty();
            assertThat(first.added()).hasSize(5);
            final var repeated = imports.importFile(TestOrganizations.PRIMARY, "export.csv", file, target, COURSE);
            assertThat(repeated.problems()).isEmpty();
            assertThat(repeated.added()).isEmpty();
            assertThat(repeated.duplicates()).hasSize(5);
        } finally {
            // Datos exclusivos del round-trip en H2; las altas del importador usan transacciones propias.
            jdbc.update("DELETE FROM teoricos.item_audit WHERE author_id IN (?, ?)", source, target);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id IN (?, ?))", source, target);
            jdbc.update("DELETE FROM teoricos.items WHERE author_id IN (?, ?)", source, target);
        }
    }

    @Test
    @DisplayName("HU114 - una sola version, sin bajas de item/version, categorias borradas ni copias CI-72")
    void onlyCurrentActiveOriginals() throws Exception {
        final ItemEntity selected = save(TEACHER, COURSE, "Anterior");
        selected.addVersion("Vigente", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW);
        items.saveAndFlush(selected);
        final ItemEntity deleted = save(TEACHER, COURSE, "Borrada");
        deleted.markDeleted(NOW);
        items.saveAndFlush(deleted);
        final ItemEntity versionDeleted = save(TEACHER, COURSE, "No recuperar anterior");
        versionDeleted.addVersion("Baja vigente", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        versionDeleted.getLatestVersion().markDeleted(NOW);
        items.saveAndFlush(versionDeleted);
        items.saveAndFlush(ItemEntity.copyOf(selected.getLatestVersion(), TEACHER, NOW));

        mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].statement").value("Vigente"))
                .andExpect(jsonPath("$.items[0].version_number").value(2))
                .andExpect(jsonPath("$.items[0].criterion.correct_value").value(false));
    }

    @Test
    @DisplayName("HU114 CA4 BDD3 - una cohorte ajena responde 403 aun si el profesor es autor")
    void unauthorizedCourseFailsClosed() throws Exception {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, UUID.fromString(TEACHER))).thenReturn(Optional.empty());
        save(TEACHER, COURSE, "Mia en curso ajeno");
        mvc.perform(as(get(URL).param("format", "json").param("cohortId", COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU114 - un docente autorizado de solo lectura exporta el curso, pero no otros cursos")
    void courseExceptionIsScopedAndAllowsReadOnlyTeacher() throws Exception {
        save(OTHER, COURSE, "Del curso compartido");
        save(OTHER, OTHER_COURSE, "Otro curso");
        teaches(COURSE);
        mvc.perform(as(get(URL).param("format", "json").param("cohortId", COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].statement").value("Del curso compartido"));
        mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    @DisplayName("HU114 - ADMIN exporta otras autorias sin pedir pertenencia a Cursos")
    void administratorCanExportAnotherBank() throws Exception {
        save(OTHER, COURSE, "Administrable");
        mvc.perform(as(get(URL).param("format", "json").param("cohortId", COURSE.toString()), TEACHER, "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("HU112/HU114 - an ADMIN of another organization never exports the primary organization items")
    void anAdministratorOfAnotherOrganizationExportsNothingFromTup() throws Exception {
        save(TEACHER, COURSE, "From the primary organization");
        mvc.perform(as(get(URL).param("format", "json").param("cohortId", COURSE.toString()), OTHER, "ADMIN",
                        TestOrganizations.OTHER_HEADER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(as(get(URL).param("format", "json").param("cohortId", COURSE.toString()), TEACHER, "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    @DisplayName("HU112/HU114 - a primary-organization category exported from another organization answers 404")
    void aCategoryOfAnotherOrganizationIsNotFound() throws Exception {
        final ItemCategoryEntity category = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, OTHER, "Primary organization HU114", NOW));
        mvc.perform(as(get(URL).param("format", "json").param("categoryId", category.getId().toString()), OTHER,
                        "ADMIN", TestOrganizations.OTHER_HEADER))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU114 - Cursos no disponible conserva 503; no habilita la descarga")
    void unavailableCoursesDoNotGrantAccess() throws Exception {
        when(courses.membershipOf(any(), any(), any()))
                .thenThrow(new CoursesUnavailableException(Duration.ofSeconds(5), new IllegalStateException("offline")));
        mvc.perform(as(get(URL).param("format", "json").param("cohortId", COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("HU114 - alumnos, servicios y anonimos no descargan claves de correccion")
    void rolesAndPrincipalTypeAreEnforced() throws Exception {
        mvc.perform(get(URL).param("format", "json")).andExpect(status().isUnauthorized());
        mvc.perform(as(get(URL).param("format", "json"), TEACHER, "STUDENT")).andExpect(status().isForbidden());
        mvc.perform(get(URL).param("format", "json").header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "test-service").header(IdentityHeaders.SERVICE_SCOPES, "ADMIN,PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU114 - valida formato obligatorio, tipo, categoria y UUID")
    void malformedParametersFail() throws Exception {
        mvc.perform(as(get(URL), TEACHER, "PROFESSOR")).andExpect(status().isBadRequest());
        for (final String format : new String[]{"", "pdf", "CSV"}) {
            mvc.perform(as(get(URL).param("format", format), TEACHER, "PROFESSOR")).andExpect(status().isBadRequest());
        }
        mvc.perform(as(get(URL).param("format", "json").param("type", "INVALID"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get(URL).param("format", "json").param("cohortId", "invalid"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get(URL).param("format", "json").param("categoryId", "9999999999"), TEACHER, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU114 HU110 BAN-07 - una categoria de un curso ajeno o dada de baja responde 404; ADMIN puede usarla "
            + "activa")
    void categoryOwnershipSurvivesTheCourseException() throws Exception {
        final ItemCategoryEntity category = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.PRIMARY, OTHER_COURSE, OTHER, "De otro curso HU114", NOW));
        // El setUp hace miembro de todo curso: aca el curso de la categoria tiene que ser ajeno.
        when(courses.membershipOf(TestOrganizations.PRIMARY, OTHER_COURSE, UUID.fromString(TEACHER)))
                .thenReturn(Optional.empty());
        teaches(COURSE);
        final var request = get(URL).param("format", "json").param("categoryId", category.getId().toString())
                .param("cohortId", COURSE.toString());
        mvc.perform(as(request, TEACHER, "PROFESSOR")).andExpect(status().isNotFound());
        mvc.perform(as(get(URL).param("format", "json").param("categoryId", category.getId().toString())
                .param("cohortId", COURSE.toString()), TEACHER, "ADMIN")).andExpect(status().isOk());
        category.markDeleted(NOW);
        categories.saveAndFlush(category);
        mvc.perform(as(get(URL).param("format", "json").param("categoryId", category.getId().toString()), TEACHER, "ADMIN"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU114 - 200 preguntas salen completas; 201 se rechazan sin archivo adjunto")
    void limitNeverTruncates() throws Exception {
        for (int index = 0; index < 200; index++) {
            save(TEACHER, COURSE, "Pregunta limite " + index);
        }
        mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(200));
        save(TEACHER, COURSE, "Pregunta 201");
        mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest()).andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION))
                .andExpect(jsonPath("$.code").value("THEORY_ITEM_EXPORT_TOO_MANY_ITEMS"))
                .andExpect(jsonPath("$.params.max").value(200))
                .andExpect(jsonPath("$.message").value(containsString("Aplicá filtros")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"csv", "xlsx", "gift", "xml"})
    @DisplayName("HU114 - una pregunta que el formato no escribe queda afuera; las demas se exportan y check dice cual y por que")
    void anIncompatibleQuestionIsLeftOutAndReported(final String format) throws Exception {
        save(TEACHER, COURSE, "Primera valida");
        final ItemEntity unsupported = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        unsupported.addVersion("Calculada", ItemType.CALCULATED, "{}", "{}", NOW);
        items.saveAndFlush(unsupported);

        mvc.perform(as(get(URL + "/check").param("format", format), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.format").value(format))
                .andExpect(jsonPath("$.exportable_count").value(1))
                .andExpect(jsonPath("$.omitted.length()").value(1))
                .andExpect(jsonPath("$.omitted[0].item_id").value(unsupported.getId()))
                .andExpect(jsonPath("$.omitted[0].statement").value("Calculada"))
                .andExpect(jsonPath("$.omitted[0].reason").value(containsString("tipo no admitido")));
        final byte[] file = mvc.perform(as(get(URL).param("format", format), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("." + format)))
                .andReturn().getResponse().getContentAsByteArray();
        if (!"xlsx".equals(format)) {
            assertThat(new String(file, StandardCharsets.UTF_8)).contains("Primera valida").doesNotContain("Calculada");
        }
        mvc.perform(as(get(URL + "/check").param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.exportable_count").value(2))
                .andExpect(jsonPath("$.omitted.length()").value(0));
    }

    @Test
    @DisplayName("HU90-CA3 (H-16) - un enunciado que no entra en una celda de XLSX queda afuera con su motivo, no 500")
    void hu90Ca3AStatementLongerThanAnXlsxCellIsLeftOut() throws Exception {
        final ItemEntity tooLong = save(TEACHER, COURSE, "x".repeat(XLSX_MAX_CELL_LENGTH + 1));
        mvc.perform(as(get(URL + "/check").param("format", "xlsx"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exportable_count").value(0))
                .andExpect(jsonPath("$.omitted[0].item_id").value(tooLong.getId()))
                .andExpect(jsonPath("$.omitted[0].reason").value(containsString("Excel")));
        mvc.perform(as(get(URL).param("format", "xlsx"), TEACHER, "PROFESSOR")).andExpect(status().isOk());
        mvc.perform(as(get(URL).param("format", "json"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "xlsx"})
    @DisplayName("HU114/HU108 - JSON y Excel exportados se importan al curso destino sin ids ajenos ni duplicados")
    void exportedFilesCanBeImportedIntoAnotherCourse(final String format) throws Exception {
        final ItemEntity original = save(TEACHER, COURSE, "Portable " + format);
        when(courses.membershipOf(TestOrganizations.PRIMARY, OTHER_COURSE, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(OTHER_COURSE, CohortRole.PROFESSOR, true, true)));
        final var download = mvc.perform(as(get(URL).param("format", format), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("." + format)))
                .andReturn().getResponse();
        if ("xlsx".equals(format)) {
            assertThat(download.getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        }
        final var upload = new MockMultipartFile("file", "banco." + format, download.getContentType(),
                download.getContentAsByteArray());
        final var response = mvc.perform(as(multipart("/api/theoretical-challenge/items/imports").file(upload)
                        .param("cohortId", OTHER_COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.added_count").value(1))
                .andExpect(jsonPath("$.rejected_count").value(0)).andReturn().getResponse();
        final long importedId = mapper.readTree(response.getContentAsByteArray()).path("added").get(0).path("item_id").asLong();
        assertThat(importedId).isNotEqualTo(original.getId());
        final var imported = items.findById(importedId).orElseThrow();
        assertThat(imported.getCourseCohortId()).isEqualTo(OTHER_COURSE);
        assertThat(imported.getAuthorId()).isEqualTo(TEACHER);
        assertThat(imported.getLatestVersion().getStatement()).isEqualTo(original.getLatestVersion().getStatement());
        mvc.perform(as(multipart("/api/theoretical-challenge/items/imports").file(upload)
                        .param("cohortId", OTHER_COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.added_count").value(0))
                .andExpect(jsonPath("$.duplicate_count").value(1))
                .andExpect(jsonPath("$.duplicates[0].item_id").value(importedId));
    }

    @Test
    @DisplayName("HU114 - JSON aplica las validaciones del alta por pregunta y conserva la importacion parcial")
    void jsonValidatesEachQuestionBeforeImporting() throws Exception {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(COURSE, CohortRole.PROFESSOR, true, true)));
        final String document = """
                {"schema_version":1,"items":[
                  {"type":"TRUE_FALSE","statement":"Pregunta valida JSON","payload":{},"criterion":{"correct_value":true}},
                  {"type":"TRUE_FALSE","statement":"Sin clave JSON","payload":{},"criterion":{}}
                ]}
                """;
        final var file = new MockMultipartFile("file", "banco.json", "application/json", document.getBytes(StandardCharsets.UTF_8));
        mvc.perform(as(multipart("/api/theoretical-challenge/items/imports").file(file)
                        .param("cohortId", COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.processed_count").value(2))
                .andExpect(jsonPath("$.added_count").value(1)).andExpect(jsonPath("$.rejected_count").value(1))
                .andExpect(jsonPath("$.errors[0].row_number").value(2));
    }

    @Test
    @DisplayName("HU114 - JSON rechaza mas de 200 preguntas antes de guardar la primera")
    void jsonImportLimitDoesNotLeavePartialData() throws Exception {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(COURSE, CohortRole.PROFESSOR, true, true)));
        final String question = "{\"type\":\"TRUE_FALSE\",\"statement\":\"Limite JSON\",\"payload\":{},"
                + "\"criterion\":{\"correct_value\":true}}";
        final String document = "{\"schema_version\":1,\"items\":[" + (question + ",").repeat(200) + question + "]}";
        final long before = items.count();
        final var file = new MockMultipartFile("file", "banco.json", "application/json", document.getBytes(StandardCharsets.UTF_8));
        mvc.perform(as(multipart("/api/theoretical-challenge/items/imports").file(file)
                        .param("cohortId", COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.too_many_rows; max: 200"));
        assertThat(items.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("HU114 - el respaldo JSON no habilita a importar a un docente de solo lectura")
    void jsonImportRequiresWritePermission() throws Exception {
        teaches(COURSE);
        final var file = new MockMultipartFile("file", "banco.json", "application/json",
                "{\"schema_version\":1,\"items\":[]}".getBytes(StandardCharsets.UTF_8));
        mvc.perform(as(multipart("/api/theoretical-challenge/items/imports").file(file)
                        .param("cohortId", COURSE.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    private ItemEntity save(final String author, final UUID course, final String statement) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, author, NOW);
        item.setCourseCohortId(course);
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        return items.saveAndFlush(item);
    }

    private void teaches(final UUID course) {
        when(courses.membershipOf(TestOrganizations.PRIMARY, course, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(course, CohortRole.PROFESSOR_READ_ONLY, true, false)));
    }

    private static <T extends AbstractMockHttpServletRequestBuilder<T>> T as(final T request, final String user,
                                                                          final String role) {
        return as(request, user, role, TestOrganizations.PRIMARY_HEADER);
    }

    private static <T extends AbstractMockHttpServletRequestBuilder<T>> T as(final T request, final String user,
                                                                          final String role, final String organization) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.ORGANIZATION_ID, organization)
                .header(IdentityHeaders.USER_ID, user).header(IdentityHeaders.USER_ROLES, role);
    }
}
