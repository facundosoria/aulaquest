package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.AnonymizationRunEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SharingScope;
import ar.edu.utn.frc.tup.p4.repositories.AnonymizationRunRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

/**
 * HU112 CA2, CA3, CA4, CA6 / BDD 1, 2, 3, 5 - Isolation A / B (another organization) per endpoint.
 *
 * <p>The rows of B belong to the <em>same</em> person ids as the callers of A, so only the organization stops them:
 * a resource of B named by id answers the same 404 as a missing id (same status, code, type, title, message
 * template, params and errors), listings and counts of A never include rows of B, and creating or copying never
 * lands in B. Without organization context a person gets the generic 404, never a default organization.</p>
 */
@SpringBootTest
class OrganizationIsolationIntegrationTest {

    private static final String API = "/api/theoretical-challenge";
    /** Issue #182: what {@link #normalized(JsonNode, String)} puts where the id was. */
    static final String ID_PLACEHOLDER = "{id}";

    private static final String TEACHER = UUID.randomUUID().toString();

    private static final String STUDENT = UUID.randomUUID().toString();

    private static final String ADMIN = UUID.randomUUID().toString();

    private static final String ITEM_BODY = "{\"statement\":\"editada\",\"type\":\"TRUE_FALSE\",\"payload\":{},"
            + "\"criterion\":{\"correct_value\":true}}";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ItemRepository items;

    @Autowired
    private ItemCategoryRepository categories;

    @Autowired
    private ContentRepository contents;

    @Autowired
    private DraftAttemptRepository drafts;

    @Autowired
    private AnonymizationRunRepository runs;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Clock clock;

    /** The course membership is CourseBankIntegrationTest's business; here every cohort is the professor's. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private final JsonMapper mapper = JsonMapper.builder().build();

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.draft_attempt");
        jdbc.update("DELETE FROM teoricos.content_items");
        jdbc.update("DELETE FROM teoricos.contents");
        jdbc.update("DELETE FROM teoricos.item_category_links");
        jdbc.update("DELETE FROM teoricos.item_categories");
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
        jdbc.update("DELETE FROM teoricos.anonymization_run");
    }

    @Test
    @DisplayName("HU112 BDD 1 / CA2: una pregunta de B pedida por A da el mismo 404 que una inexistente, en GET, PUT y DELETE")
    void aQuestionOfAnotherOrganizationIsNotFound() throws Exception {
        final long foreign = item(TestOrganizations.OTHER, TEACHER, null).getId();
        final long missing = foreign + 10_000;

        for (final String verb : new String[] {"GET", "PUT", "DELETE"}) {
            assertSameNotFound(
                    mvc.perform(teacher(itemRequest(verb, foreign))).andReturn(),
                    mvc.perform(teacher(itemRequest(verb, missing))).andReturn(),
                    String.valueOf(foreign), String.valueOf(missing));
        }
        assertThat(items.findById(foreign)).get().extracting(ItemEntity::getDeletedAt)
                .as("el DELETE de A no da de baja la pregunta de B").isNull();
    }

    @Test
    @DisplayName("HU112 BDD 2 / CA3: el banco y sus totales de A no cuentan las preguntas de B")
    void theBankOfANeverListsB() throws Exception {
        item(TestOrganizations.PRIMARY, TEACHER, null);
        item(TestOrganizations.OTHER, TEACHER, null);
        item(TestOrganizations.OTHER, TEACHER, null);

        final JsonNode page = body(mvc.perform(teacher(get(API + "/items"))).andExpect(status().isOk()).andReturn());

        assertThat(page.path("content")).hasSize(1);
        assertThat(page.path("total_elements").asLong()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU112 CA2/CA3: las categorias de B no se listan y borrar una da el 404 de una inexistente")
    void categoriesOfBAreInvisible() throws Exception {
        final UUID course = UUID.randomUUID();
        categories.saveAndFlush(new ItemCategoryEntity(TestOrganizations.PRIMARY, course, TEACHER, "Procesos",
                clock.instant()));
        final long foreign = categories.saveAndFlush(
                new ItemCategoryEntity(TestOrganizations.OTHER, course, TEACHER, "Memoria", clock.instant())).getId();

        final JsonNode listed = body(mvc.perform(teacher(get(API + "/item-categories")
                .param("cohortId", course.toString()))).andReturn());
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).path("name").asText()).isEqualTo("Procesos");

        assertSameNotFound(mvc.perform(teacher(delete(API + "/item-categories/" + foreign))).andReturn(),
                mvc.perform(teacher(delete(API + "/item-categories/" + (foreign + 10_000)))).andReturn(),
                String.valueOf(foreign), String.valueOf(foreign + 10_000));
    }

    @Test
    @DisplayName("HU112 CA6: una publicacion ORGANIZATION de B no se ve en A; una PLATFORM se ve sin autor")
    void theCatalogueShowsOnlyOwnOrPlatformPublications() throws Exception {
        item(TestOrganizations.OTHER, TEACHER, SharingScope.ORGANIZATION);
        final long platform = item(TestOrganizations.OTHER, TEACHER, SharingScope.PLATFORM).getId();
        final long own = item(TestOrganizations.PRIMARY, TEACHER, SharingScope.ORGANIZATION).getId();

        final JsonNode rows = body(mvc.perform(teacher(get(API + "/items/marketplace"))).andReturn()).path("content");

        assertThat(rows).hasSize(2);
        for (final JsonNode row : rows) {
            if (row.path("item_id").asLong() == platform) {
                assertThat(row.path("author_id").isNull()).as("el autor de otra organizacion no se revela").isTrue();
                assertThat(row.path("sharing_scope").asText()).isEqualTo("PLATFORM");
            } else {
                assertThat(row.path("item_id").asLong()).isEqualTo(own);
                assertThat(row.path("author_id").asText()).isEqualTo(TEACHER);
            }
        }
    }

    @Test
    @DisplayName("HU112 BDD 3 / CA6: copiar una publicacion PLATFORM de B la crea en A; una ORGANIZATION de B da 404")
    void copyingCrossesOnlyAPlatformPublication() throws Exception {
        final long organizationOnly = item(TestOrganizations.OTHER, TEACHER, SharingScope.ORGANIZATION).getId();
        final long platform = item(TestOrganizations.OTHER, TEACHER, SharingScope.PLATFORM).getId();
        final String course = "?cohortId=" + UUID.randomUUID();

        assertSameNotFound(mvc.perform(teacher(post(API + "/items/marketplace/" + organizationOnly + "/copy" + course)))
                        .andReturn(),
                mvc.perform(teacher(post(API + "/items/marketplace/" + (platform + 10_000) + "/copy" + course)))
                        .andReturn(),
                String.valueOf(organizationOnly), String.valueOf(platform + 10_000));

        final JsonNode copy = body(mvc.perform(teacher(post(API + "/items/marketplace/" + platform + "/copy" + course)))
                .andExpect(status().is2xxSuccessful()).andReturn());
        final ItemEntity copied = items.findById(copy.path("item_id").asLong()).orElseThrow();
        assertThat(copied.getOrganizationId()).as("la copia nace en la organizacion de quien copia")
                .isEqualTo(TestOrganizations.PRIMARY);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?", Integer.class,
                platform)).as("la original de B no cambia").isEqualTo(1);
    }

    @Test
    @DisplayName("HU112 CA2/CA3: los contenidos de B no se listan y su vista docente da el 404 de uno inexistente")
    void contentsOfBAreInvisible() throws Exception {
        contentFor(TestOrganizations.PRIMARY);
        final UUID foreign = contentFor(TestOrganizations.OTHER);
        final UUID missing = UUID.randomUUID();

        final JsonNode page = body(mvc.perform(teacher(get(API + "/contents"))).andReturn());
        assertThat(page.path("items")).hasSize(1);
        assertThat(page.path("total_elements").asLong()).isEqualTo(1);

        assertSameNotFound(mvc.perform(teacher(get(API + "/contents/" + foreign + "/teacher-view"))).andReturn(),
                mvc.perform(teacher(get(API + "/contents/" + missing + "/teacher-view"))).andReturn(),
                foreign.toString(), missing.toString());
    }

    @Test
    @DisplayName("HU112 CA2: el intento del mismo alumno en un contenido de B da el 404 de uno inexistente")
    void anAttemptOfBIsNotFound() throws Exception {
        final UUID foreign = attempt(contentFor(TestOrganizations.OTHER), STUDENT);
        final UUID missing = UUID.randomUUID();

        assertSameNotFound(mvc.perform(student(get(API + "/attempts/" + foreign + "/student-view"))).andReturn(),
                mvc.perform(student(get(API + "/attempts/" + missing + "/student-view"))).andReturn(),
                foreign.toString(), missing.toString());
    }

    @Test
    @DisplayName("HU112 CA2: el ADMIN de A no anonimiza intentos de B ni ve ejecuciones de B")
    void anonymizationNeverTouchesB() throws Exception {
        final String old = UUID.randomUUID().toString();
        final UUID foreign = attempt(contentFor(TestOrganizations.OTHER), old);
        jdbc.update("UPDATE teoricos.draft_attempt SET created_at = ?, updated_at = ?, closed = true WHERE delivery_id = ?",
                Timestamp.from(Instant.parse("2015-01-01T00:00:00Z")),
                Timestamp.from(Instant.parse("2015-01-01T00:00:00Z")), foreign);
        runs.saveAndFlush(new AnonymizationRunEntity(UUID.randomUUID(), TestOrganizations.OTHER, ADMIN,
                clock.instant(), 5, new AnonymizationRunEntity.Counts(1, 1, 1)));

        final JsonNode run = body(mvc.perform(admin(post(API + "/admin/anonymizations")
                .contentType(MediaType.APPLICATION_JSON).content("{\"student_ids\":[\"" + old + "\"]}"))).andReturn());

        assertThat(run.path("anonymized_attempts").asInt()).isZero();
        assertThat(drafts.findByDeliveryId(foreign).orElseThrow().getStudentId()).isEqualTo(old);
        final JsonNode history = body(mvc.perform(admin(get(API + "/admin/anonymizations"))).andReturn());
        assertThat(history.path("total_elements").asLong()).as("solo la ejecucion de A").isEqualTo(1);
    }

    @Test
    @DisplayName("HU112 BDD 5 / CA4: una persona sin X-Organization-Id, o con uno mal formado, recibe 404; lo publico sigue anonimo")
    void aPersonWithoutOrganizationGetsTheGenericNotFound() throws Exception {
        final JsonNode none = body(mvc.perform(get(API + "/contents")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound()).andReturn());
        assertThat(none.path("code").asText()).isEqualTo("NOT_FOUND");

        mvc.perform(get(API + "/contents")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, "tup")
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound());

        mvc.perform(get(API + "/public/ping")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("P8: un servicio sin X-Organization-Id recibe organization-required con problem+json")
    void aServiceWithoutOrganizationReceivesTheTypedForbiddenProblem() throws Exception {
        final MvcResult result = mvc.perform(engineWithoutOrganization(get(API + "/challenges/"
                        + UUID.randomUUID() + "/content-exists")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn();

        assertThat(body(result).path("type").asText())
                .isEqualTo("https://tpi.utn.frc/errors/organization-required");
    }

    @Test
    @DisplayName("Issue #189 / HU112: el motor recibe el mismo 404 THEORY_ATTEMPT_NOT_FOUND por un intento de B que por uno inexistente")
    void issue189TheEngineGetsTheSameMissingAttemptForAnAttemptOfB() throws Exception {
        final UUID foreign = attempt(contentFor(TestOrganizations.OTHER), STUDENT);
        final UUID missing = UUID.randomUUID();

        for (final String read : List.of("/finalized", "/correction")) {
            final MvcResult ofB = mvc.perform(engineWithScope(get(API + "/attempts/" + foreign + read),
                    ServiceScopes.CORRECTION_REQUEST)).andReturn();
            final MvcResult none = mvc.perform(engineWithScope(get(API + "/attempts/" + missing + read),
                    ServiceScopes.CORRECTION_REQUEST)).andReturn();
            assertSameNotFound(ofB, none, foreign.toString(), missing.toString());
            assertThat(body(none).path("code").asText()).as(read).isEqualTo("THEORY_ATTEMPT_NOT_FOUND");
        }
    }

    @Test
    @DisplayName("Issue #189 / HU112: el alumno recibe el mismo 404 THEORY_ATTEMPT_NOT_FOUND por un intento de B que por uno inexistente")
    void issue189TheStudentGetsTheSameMissingAttemptForAnAttemptOfB() throws Exception {
        final UUID foreign = attempt(contentFor(TestOrganizations.OTHER), STUDENT);
        final UUID missing = UUID.randomUUID();

        final MvcResult ofB = mvc.perform(student(get(API + "/attempts/" + foreign + "/result"))).andReturn();
        final MvcResult none = mvc.perform(student(get(API + "/attempts/" + missing + "/result"))).andReturn();
        assertSameNotFound(ofB, none, foreign.toString(), missing.toString());
        assertThat(body(ofB).path("code").asText()).isEqualTo("THEORY_ATTEMPT_NOT_FOUND");
    }

    @Test
    @DisplayName("P8: el organization_id que contradice el header recibe organization-mismatch")
    void theEngineAssertingAnotherOrganizationGetsTypedForbidden() throws Exception {
        final UUID own = attempt(contentFor(TestOrganizations.PRIMARY), STUDENT);

        final MvcResult result = mvc.perform(engine(get(API + "/attempts/" + own + "/finalized")
                        .param("organization_id", TestOrganizations.OTHER_HEADER))
                        .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn();

        assertThat(body(result).path("type").asText())
                .isEqualTo("https://tpi.utn.frc/errors/organization-mismatch");
    }

    @Test
    @DisplayName("HU112 CA2: la telemetria sobre un intento del mismo alumno en un contenido de B da el 404 de uno inexistente")
    void telemetryOnAnAttemptOfBIsNotFound() throws Exception {
        final UUID foreign = attempt(contentFor(TestOrganizations.OTHER), STUDENT);
        final UUID missing = UUID.randomUUID();

        assertSameNotFound(mvc.perform(student(telemetry(foreign))).andReturn(),
                mvc.perform(student(telemetry(missing))).andReturn(), foreign.toString(), missing.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.attempt_telemetry_event", Integer.class))
                .as("no se guarda telemetria del intento de B").isZero();
    }

    @Test
    @DisplayName("P8: content-exists lo lee el motor con su scope en su organizacion; otra organizacion o sin scope, 403")
    void contentExistsIsReadByTheEngineWithItsScopeOnly() throws Exception {
        final UUID challenge = contents.findById(contentFor(TestOrganizations.PRIMARY)).orElseThrow().getChallengeId();

        final JsonNode own = body(mvc.perform(engineWithScope(get(API + "/challenges/" + challenge + "/content-exists")
                        .param("organization_id", TestOrganizations.PRIMARY_HEADER), ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isOk()).andReturn());
        assertThat(own.path("content_exists").asBoolean()).isTrue();

        mvc.perform(engineWithScope(get(API + "/challenges/" + challenge + "/content-exists")
                        .param("organization_id", TestOrganizations.OTHER_HEADER), ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isForbidden());
        mvc.perform(engine(get(API + "/challenges/" + challenge + "/content-exists")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("P8 (issue #196): el descriptor lo lee el motor con correction.request o con el de copia; otra "
            + "organizacion, 403; sin scope, 403")
    void theDescriptorIsReadByTheEngineWithItsReadOrCopyScope() throws Exception {
        final UUID challenge = contents.findById(contentFor(TestOrganizations.PRIMARY)).orElseThrow().getChallengeId();

        mvc.perform(engineWithScope(get(API + "/contents/" + challenge + "/descriptor")
                        .param("organization_id", TestOrganizations.PRIMARY_HEADER),
                        ContentMarketplaceController.COPY_SCOPE))
                .andExpect(status().isOk());
        mvc.perform(engineWithScope(get(API + "/contents/" + challenge + "/descriptor")
                        .param("organization_id", TestOrganizations.PRIMARY_HEADER),
                        ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isOk());
        mvc.perform(engineWithScope(get(API + "/contents/" + challenge + "/descriptor")
                        .param("organization_id", TestOrganizations.OTHER_HEADER),
                        ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isForbidden());
        mvc.perform(engineWithScope(get(API + "/contents/" + challenge + "/descriptor")
                        .param("organization_id", TestOrganizations.OTHER_HEADER),
                        ContentMarketplaceController.COPY_SCOPE))
                .andExpect(status().isForbidden());
        mvc.perform(engineWithScope(get(API + "/contents/" + UUID.randomUUID() + "/descriptor"),
                        ContentMarketplaceController.COPY_SCOPE))
                .andExpect(status().isNotFound());
        mvc.perform(engine(get(API + "/contents/" + challenge + "/descriptor")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU112 CA2: la nota de un intento de otra organizacion da el mismo 404 que un intento inexistente (issue #189)")
    void theCorrectionOfAnotherOrganizationIsNotFound() throws Exception {
        final UUID foreign = attempt(contentFor(TestOrganizations.OTHER), STUDENT);
        final UUID missing = UUID.randomUUID();

        assertSameNotFound(mvc.perform(engine(get(API + "/attempts/" + foreign + "/correction"))
                        .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST)).andReturn(),
                mvc.perform(engine(get(API + "/attempts/" + missing + "/correction"))
                        .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST)).andReturn(),
                foreign.toString(), missing.toString());
    }

    @Test
    @DisplayName("HU112 CA2: apelar o listar apelaciones de un intento del mismo alumno en B da el 404 de uno inexistente")
    void theAppealsOfAnAttemptOfBAreNotFound() throws Exception {
        final UUID foreign = attempt(contentFor(TestOrganizations.OTHER), STUDENT);
        final UUID missing = UUID.randomUUID();

        assertSameNotFound(mvc.perform(student(get(API + "/attempts/" + foreign + "/appeals"))).andReturn(),
                mvc.perform(student(get(API + "/attempts/" + missing + "/appeals"))).andReturn(),
                foreign.toString(), missing.toString());
        assertSameNotFound(mvc.perform(student(appeal(foreign))).andReturn(),
                mvc.perform(student(appeal(missing))).andReturn(), foreign.toString(), missing.toString());
    }

    @Test
    @DisplayName("HU112 CA2 / HU108: un archivo importado por una persona de B crea sus preguntas en B, nunca en A")
    void anImportCreatesTheQuestionsInTheCallersOrganization() throws Exception {
        final byte[] template = new ClassPathResource("import/item-import-template.csv").getContentAsByteArray();

        mvc.perform(multipart(API + "/items/imports").file(new MockMultipartFile("file", "preguntas.csv", "text/csv",
                                template)).param("cohortId", UUID.randomUUID().toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.OTHER_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT DISTINCT organization_id FROM teoricos.items", UUID.class))
                .containsExactly(TestOrganizations.OTHER);
        final JsonNode bankOfPrimary = body(mvc.perform(teacher(get(API + "/items"))).andReturn());
        assertThat(bankOfPrimary.path("total_elements").asLong()).as("el banco de A no ve lo importado en B").isZero();
    }

    private static MockHttpServletRequestBuilder appeal(final UUID attempt) {
        return post(API + "/attempts/" + attempt + "/questions/1/appeal").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"No se considero el segundo punto\"}");
    }

    private static MockHttpServletRequestBuilder telemetry(final UUID attempt) {
        return post(API + "/attempts/" + attempt + "/telemetry").contentType(MediaType.APPLICATION_JSON)
                .content("{\"events\":[{\"seq\":1,\"type\":\"WINDOW_BLUR\",\"client_ts\":\"" + Instant.now() + "\","
                        + "\"data\":{}}]}");
    }

    private MockHttpServletRequestBuilder itemRequest(final String verb, final long id) {
        return switch (verb) {
            case "PUT" -> put(API + "/items/" + id).contentType(MediaType.APPLICATION_JSON).content(ITEM_BODY);
            case "DELETE" -> delete(API + "/items/" + id);
            default -> get(API + "/items/" + id);
        };
    }

    /**
     * The 404 of a resource of B and the one of a missing resource are the same body: only the id in the path, and
     * therefore in {@code instance} and in the message, and the timestamp change.
     */
    @Test
    @DisplayName("P8: deactivation-check lo lee el motor con su scope en su organizacion; otra organizacion, otro "
            + "servicio o sin scope, 403")
    void theDeactivationCheckIsReadByTheEngineWithItsScopeOnly() throws Exception {
        final UUID challenge = contents.findById(contentFor(TestOrganizations.PRIMARY)).orElseThrow().getChallengeId();

        mvc.perform(engineWithScope(get(API + "/challenges/" + challenge + "/deactivation-check")
                        .param("organization_id", TestOrganizations.PRIMARY_HEADER), ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));
        mvc.perform(engineWithScope(get(API + "/challenges/" + challenge + "/deactivation-check")
                        .param("organization_id", TestOrganizations.OTHER_HEADER), ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isForbidden());
        mvc.perform(engine(get(API + "/challenges/" + challenge + "/deactivation-check")))
                .andExpect(status().isForbidden());
        mvc.perform(get(API + "/challenges/" + challenge + "/deactivation-check")
                        .param("organization_id", TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "otro-servicio")
                        .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST))
                .andExpect(status().isForbidden());
    }

    private void assertSameNotFound(final MvcResult foreign, final MvcResult missing, final String foreignId,
                                    final String missingId) throws Exception {
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(foreign.getResponse().getContentType()).isEqualTo(missing.getResponse().getContentType());
        assertThat(normalized(foreign, foreignId)).isEqualTo(normalized(missing, missingId));
    }

    private JsonNode normalized(final MvcResult result, final String id) throws Exception {
        return normalized(mapper.readTree(result.getResponse().getContentAsString()), id);
    }

    /**
     * Issue #182: replaces the id only where it is a whole JSON value or a whole token inside a string (such as
     * {@code /items/{id}}), never as a raw substring: a numeric id like {@code 4} must not touch {@code 404},
     * and {@code status} is left alone even when the id is {@code 404}.
     *
     * @param body the parsed 404 body
     * @param id   the id the request used
     * @return a copy without {@code timestamp} and with the id replaced by {@code {id}}
     */
    static JsonNode normalized(final JsonNode body, final String id) {
        final ObjectNode node = (ObjectNode) replaceId(body.deepCopy(), id);
        node.remove("timestamp");
        return node;
    }

    private static JsonNode replaceId(final JsonNode node, final String id) {
        if (node.isObject()) {
            final ObjectNode object = (ObjectNode) node;
            for (final String name : List.copyOf(object.propertyNames())) {
                // The HTTP status is never the id, even when the id happens to be 404.
                if (!"status".equals(name)) {
                    object.set(name, replaceId(object.get(name), id));
                }
            }
            return object;
        }
        if (node.isArray()) {
            final ArrayNode array = (ArrayNode) node;
            for (int i = 0; i < array.size(); i++) {
                array.set(i, replaceId(array.get(i), id));
            }
            return array;
        }
        if (node.isNumber() && node.asString().equals(id)) {
            return JsonNodeFactory.instance.stringNode(ID_PLACEHOLDER);
        }
        if (node.isString()) {
            final Matcher token = Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(id) + "(?![A-Za-z0-9_-])")
                    .matcher(node.asString());
            return JsonNodeFactory.instance.stringNode(token.replaceAll(Matcher.quoteReplacement(ID_PLACEHOLDER)));
        }
        return node;
    }

    private JsonNode body(final MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private ItemEntity item(final UUID organization, final String author, final SharingScope scope) {
        final Instant now = clock.instant();
        final ItemEntity item = new ItemEntity(organization, author, now);
        item.setCourseCohortId(UUID.randomUUID());
        item.addVersion("Java es un lenguaje compilado a bytecode.", ItemType.TRUE_FALSE, "{}",
                "{\"correct_value\":true}", now);
        if (scope != null) {
            item.share(UUID.randomUUID(), scope, now);
        }
        return items.saveAndFlush(item);
    }

    private UUID contentFor(final UUID organization) {
        final Instant now = clock.instant();
        final ItemEntity item = new ItemEntity(organization, TEACHER, now);
        item.addVersion("Pregunta", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.saveAndFlush(item);
        final ContentEntity content = new ContentEntity(organization, UUID.randomUUID(), TEACHER, now);
        content.setChallengeId(UUID.randomUUID());
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(saved.getVersions().getFirst(), 1, new BigDecimal("100.00"));
        return contents.saveAndFlush(content).getId();
    }

    private UUID attempt(final UUID content, final String student) {
        final UUID delivery = UUID.randomUUID();
        final Instant now = clock.instant();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(delivery).contentId(content).studentId(student)
                .presentedVersions("[]").answers("[]").closed(false).createdAt(now).updatedAt(now).build());
        return delivery;
    }

    private static MockHttpServletRequestBuilder teacher(final MockHttpServletRequestBuilder request) {
        return person(request, TEACHER, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder student(final MockHttpServletRequestBuilder request) {
        return person(request, STUDENT, "STUDENT");
    }

    private static MockHttpServletRequestBuilder admin(final MockHttpServletRequestBuilder request) {
        return person(request, ADMIN, "ADMIN");
    }

    private static MockHttpServletRequestBuilder person(final MockHttpServletRequestBuilder request, final String user,
                                                        final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user)
                .header(IdentityHeaders.USER_ROLES, role);
    }

    private static MockHttpServletRequestBuilder engine(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
    }

    private static MockHttpServletRequestBuilder engineWithScope(final MockHttpServletRequestBuilder request,
                                                                 final String scope) {
        return engine(request).header(IdentityHeaders.SERVICE_SCOPES, scope);
    }

    private static MockHttpServletRequestBuilder engineWithoutOrganization(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
    }
}
