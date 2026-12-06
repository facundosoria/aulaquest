package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.ContentMarketplace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU89 - La copia de contenido que pide el marketplace del motor (G09-HU46), de punta a punta
 * sobre H2: el motor lee la revision, copia, reintenta y reconcilia.
 */
@SpringBootTest
class ContentMarketplaceIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String COPY_SCOPE = ContentMarketplaceController.COPY_SCOPE;
    /** Un scope que nadie ofrece: ni el de lectura ni el de copia del descriptor. */
    private static final String NOT_A_REAL_SCOPE = "theoretical-challenge.not-a-real-scope";

    private static final String MULTIPLE_CHOICE = """
            {"type": "MULTIPLE_CHOICE", "statement": "%s",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": 0}}
            """;
    private static final String ORDERING = """
            {"type": "ORDERING", "statement": "Ordene las fases de la compilacion",
             "payload": {"items": ["Lexico", "Sintactico", "Semantico"]},
             "criterion": {"order": ["Lexico", "Sintactico", "Semantico"]}}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private ContentMarketplace marketplace;

    private MockMvc mvc;

    private final String author = UUID.randomUUID().toString();
    private final UUID target = UUID.randomUUID();
    private final UUID sourceChallenge = UUID.randomUUID();
    private final List<UUID> challenges = new ArrayList<>(List.of(sourceChallenge));

    private long bankChoice;
    private UUID sourceContent;

    @BeforeEach
    void aPublishedChallengeWithTwoQuestions() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        final JsonNode choice = createItem(author, MULTIPLE_CHOICE.formatted("Que lenguaje compila a bytecode?"));
        final JsonNode ordering = createItem(author, ORDERING);
        bankChoice = choice.path("item_id").asLong();
        sourceContent = compose(author, sourceChallenge, Map.of(
                choice.path("item_version_id").asLong(), "60.00",
                ordering.path("item_version_id").asLong(), "40.00"));
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        for (final UUID challenge : challenges) {
            jdbc.update("DELETE FROM teoricos.content_copies WHERE new_challenge_id = ?", challenge);
            jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
            jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
            jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
        }
        for (final String owner : List.of(author, target.toString())) {
            jdbc.update("DELETE FROM teoricos.item_audit WHERE author_id = ?", owner);
        }
        // Las copias apuntan a las preguntas del banco: se borran antes.
        for (final String kind : List.of("source_item_id IS NOT NULL", "source_item_id IS NULL")) {
            for (final String owner : List.of(target.toString(), author)) {
                jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN "
                        + "(SELECT id FROM teoricos.items WHERE author_id = ? AND " + kind + ")", owner);
                jdbc.update("DELETE FROM teoricos.items WHERE author_id = ? AND " + kind, owner);
            }
        }
    }

    @Test
    @DisplayName("HU51 (CI-54): la copia del marketplace no hereda la cohorte del original; queda sin curso "
            + "identificado hasta que el Motor mande la cohorte destino")
    void aCopyDoesNotInheritTheSourceCohort() throws Exception {
        jdbc.update("UPDATE teoricos.contents SET course_cohort_id = ? WHERE id = ?", UUID.randomUUID(), sourceContent);
        final UUID destination = newChallenge();
        final String response = copy(asEngine(), sourceChallenge, revision(), destination, target)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final UUID copied = UUID.fromString(mapper.readTree(response).path("content_id").asString());

        assertThat(jdbc.queryForObject("SELECT course_cohort_id FROM teoricos.contents WHERE id = ?", UUID.class,
                copied)).isNull();
    }

    @Test
    @DisplayName("HU89 CA1 - copia nueva: 201, un contenido del profesor destino con las mismas preguntas, "
            + "puntajes y configuracion, su dueno, su auditoria y el aviso al motor")
    void aNewCopyCreatesAnIndependentContent() throws Exception {
        final UUID destination = newChallenge();
        final String response = copy(asEngine(), sourceChallenge, revision(), destination, target)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.challenge_id").value(destination.toString()))
                .andExpect(jsonPath("$.author_id").value(target.toString()))
                .andReturn().getResponse().getContentAsString();
        final UUID copied = UUID.fromString(mapper.readTree(response).path("content_id").asString());

        assertThat(copied).isNotEqualTo(sourceContent);
        assertThat(jdbc.queryForMap("SELECT author_id, challenge_id, total_points, grade_scale, quiz_mode "
                + "FROM teoricos.contents WHERE id = ?", copied))
                .containsEntry("AUTHOR_ID", target.toString())
                .containsEntry("CHALLENGE_ID", destination)
                .containsEntry("QUIZ_MODE", "STANDARD");
        assertThat(jdbc.queryForList("SELECT ci.points FROM teoricos.content_items ci WHERE ci.content_id = ? "
                + "ORDER BY ci.item_order", BigDecimal.class, copied))
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("60.00"), new BigDecimal("40.00"));
        assertThat(jdbc.queryForList("SELECT i.author_id FROM teoricos.content_items ci "
                + "JOIN teoricos.item_versions v ON v.id = ci.item_version_id "
                + "JOIN teoricos.items i ON i.id = v.item_id WHERE ci.content_id = ?", String.class, copied))
                .as("las preguntas son copias del profesor destino, no las del autor")
                .containsOnly(target.toString()).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT author_id FROM teoricos.challenge_owner WHERE challenge_id = ?",
                String.class, destination)).isEqualTo(target.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event WHERE kafka_key = ? "
                + "AND event_type = 'THEORETICAL_CONTENT_PERSISTED'", Integer.class, destination.toString()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_audit WHERE author_id = ? "
                + "AND operation = 'CREATE'", Integer.class, target.toString())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT author_id FROM teoricos.contents WHERE id = ?", String.class,
                sourceContent)).as("el original queda intacto").isEqualTo(author);
    }

    @Test
    @DisplayName("HU89 CA2 - reintento igual: 200 con el mismo content_id y sin filas nuevas, aunque el origen "
            + "haya cambiado; con otro dato, 409")
    void aReplayReturnsTheSameCopyEvenAfterTheSourceChanges() throws Exception {
        final UUID destination = newChallenge();
        final String revision = revision();
        final String first = copy(asEngine(), sourceChallenge, revision, destination, target)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        final String contentId = mapper.readTree(first).path("content_id").asString();

        editSourceQuestion("Que lenguaje corre sobre la JVM?");
        assertThat(revision()).as("la edicion cambio la revision del origen").isNotEqualTo(revision);

        copy(asEngine(), sourceChallenge, revision, destination, target).andExpect(status().isOk())
                .andExpect(jsonPath("$.content_id").value(contentId))
                .andExpect(jsonPath("$.author_id").value(target.toString()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?",
                Integer.class, destination)).isEqualTo(1);

        copy(asEngine(), sourceChallenge, revision, destination, UUID.randomUUID()).andExpect(status().isConflict());
        copy(asEngine(), sourceChallenge, revision(), destination, target).andExpect(status().isConflict());
        copy(asEngine(), UUID.randomUUID(), revision, destination, target).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HU89 CA3 - revision vencida: 409 y no se crea nada; desafio sin contenido: 404")
    void aStaleRevisionOrAMissingSourceCreatesNothing() throws Exception {
        final UUID destination = newChallenge();
        final String revision = revision();
        editSourceQuestion("Que lenguaje corre sobre la JVM?");

        copy(asEngine(), sourceChallenge, revision, destination, target).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("source_revision: content.copy.stale_revision"));
        copy(asEngine(), UUID.randomUUID(), revision(), destination, target).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?",
                Integer.class, destination)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.challenge_owner WHERE challenge_id = ?",
                Integer.class, destination)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.items WHERE author_id = ?",
                Integer.class, target.toString())).isZero();
    }

    @Test
    @DisplayName("F-01: copiar con destination_course_cohort_id deja la copia en la cohorte, con provenance")
    void aCopyToACohortBelongsToTheCohort() throws Exception {
        final UUID destination = newChallenge();
        final UUID cohort = UUID.randomUUID();
        final String revision = revision();
        final String template = """
                {"source_revision": "%s", "new_challenge_id": "%s", "target_professor_id": "%s",
                 "destination_course_cohort_id": "%s"}
                """;
        final String body = template.formatted(revision, destination, target, cohort);

        mvc.perform(asEngine(post(BASE + "/contents/" + sourceChallenge + "/copy"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        final Map<String, Object> stored = jdbc.queryForMap("SELECT owner_type, owner_id, course_cohort_id, "
                + "source_challenge_id, source_version, created_by, last_edited_by FROM teoricos.contents "
                + "WHERE challenge_id = ?", destination);
        assertThat(stored.get("owner_type")).isEqualTo("COHORT");
        assertThat(stored.get("owner_id")).isEqualTo(cohort);
        assertThat(stored.get("course_cohort_id")).isEqualTo(cohort);
        assertThat(stored.get("source_challenge_id")).isEqualTo(sourceChallenge);
        assertThat(stored.get("source_version")).isEqualTo(revision);
        assertThat(stored.get("created_by")).isEqualTo(target);
        assertThat(stored.get("last_edited_by")).isEqualTo(target);
        assertThat(jdbc.queryForObject("SELECT destination_course_cohort_id FROM teoricos.content_copies "
                + "WHERE new_challenge_id = ?", UUID.class, destination)).isEqualTo(cohort);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ? "
                + "AND owner_id = ? AND course_cohort_id = ?", Integer.class, sourceChallenge, cohort, cohort))
                .as("el original sigue siendo de su dueno: copiar no lo toca").isZero();

        mvc.perform(asEngine(post(BASE + "/contents/" + sourceChallenge + "/copy"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(asEngine(post(BASE + "/contents/" + sourceChallenge + "/copy"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(template.formatted(revision, destination, target, UUID.randomUUID())))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HU89 CA4 - consulta de copia: 404 antes de copiar, 200 con los mismos datos despues")
    void theEngineReconcilesByDestination() throws Exception {
        final UUID destination = newChallenge();
        mvc.perform(asEngine(get(BASE + "/contents/copies/" + destination))).andExpect(status().isNotFound());

        final String created = copy(asEngine(), sourceChallenge, revision(), destination, target)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        mvc.perform(asEngine(get(BASE + "/contents/copies/" + destination))).andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(destination.toString()))
                .andExpect(jsonPath("$.content_id").value(mapper.readTree(created).path("content_id").asString()))
                .andExpect(jsonPath("$.author_id").value(target.toString()));
    }

    @Test
    @DisplayName("HU89 CA5 - descriptor sin claves de correccion, con una revision estable que cambia al editar "
            + "una pregunta o un puntaje; sin ninguno de sus dos scopes el motor recibe 403")
    void theDescriptorHidesTheKeysAndTracksTheDefinition() throws Exception {
        mvc.perform(TestOrganizations.withPrimaryScope(asService(ENGINE, NOT_A_REAL_SCOPE)
                        .apply(get(BASE + "/contents/" + sourceChallenge + "/descriptor"))))
                .andExpect(status().isForbidden());

        final String body = mvc.perform(asEngine(get(BASE + "/contents/" + sourceChallenge + "/descriptor")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_id").value(sourceContent.toString()))
                .andExpect(jsonPath("$.questions.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("criterion", "correct_index", "option_ids");
        assertThat(mapper.readTree(body).path("source_revision").asString()).startsWith("sha256:");

        final String revision = revision();
        assertThat(revision()).as("dos lecturas de lo mismo dan la misma revision").isEqualTo(revision);

        updatePoints("50.00", "50.00");
        final String afterPoints = revision();
        assertThat(afterPoints).as("un puntaje distinto cambia la revision").isNotEqualTo(revision);

        editSourceQuestion("Que lenguaje corre sobre la JVM?");
        assertThat(revision()).as("una version nueva de una pregunta cambia la revision").isNotEqualTo(afterPoints);
    }

    @Test
    @DisplayName("Issue #196 - el motor lee el descriptor con correction.request, el scope de sus lecturas, para "
            + "la vista previa y la publicacion")
    void theEngineReadsTheDescriptorWithItsReadScope() throws Exception {
        mvc.perform(TestOrganizations.withPrimaryScope(asService(ENGINE, ServiceScopes.CORRECTION_REQUEST)
                        .apply(get(BASE + "/contents/" + sourceChallenge + "/descriptor"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_id").value(sourceContent.toString()));
        mvc.perform(TestOrganizations.withPrimaryScope(asService("practical-challenge-service",
                                ServiceScopes.CORRECTION_REQUEST)
                        .apply(get(BASE + "/contents/" + sourceChallenge + "/descriptor"))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU89 CA1 (CI-68) - la copia lleva la version vigente de cada pregunta, no la compuesta")
    void theCopyCarriesTheCurrentVersion() throws Exception {
        editSourceQuestion("Que lenguaje corre sobre la JVM?");
        final UUID destination = newChallenge();
        final String response = copy(asEngine(), sourceChallenge, revision(), destination, target)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        final UUID copied = UUID.fromString(mapper.readTree(response).path("content_id").asString());

        assertThat(jdbc.queryForObject("SELECT v.statement FROM teoricos.content_items ci "
                + "JOIN teoricos.item_versions v ON v.id = ci.item_version_id "
                + "WHERE ci.content_id = ? AND ci.item_order = 1", String.class, copied))
                .isEqualTo("Que lenguaje corre sobre la JVM?");
    }

    @Test
    @DisplayName("HU89 CA9 (CI-78) - sin el scope, otro servicio o un usuario: 403; sin identidad: 401; "
            + "y no se copia nada")
    void onlyTheEngineWithTheCopyScopeCopies() throws Exception {
        final UUID destination = newChallenge();
        final String revision = revision();

        copy(asService(ENGINE, ""), sourceChallenge, revision, destination, target).andExpect(status().isForbidden());
        copy(asService("practical-challenge-service", COPY_SCOPE), sourceChallenge, revision, destination, target)
                .andExpect(status().isForbidden());
        copy(request -> request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, author).header(IdentityHeaders.USER_ROLES, "PROFESSOR"),
                sourceChallenge, revision, destination, target).andExpect(status().isForbidden());
        copy(request -> request, sourceChallenge, revision, destination, target).andExpect(status().isUnauthorized());
        mvc.perform(asService(ENGINE, "").apply(get(BASE + "/contents/copies/" + destination)))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?",
                Integer.class, destination)).isZero();
        copy(asEngine(), sourceChallenge, revision, destination, target).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("P8: service copies require organization context and malformed assertions are rejected")
    void aServiceCopyRequiresOrganizationContext() throws Exception {
        final UUID destination = newChallenge();
        final String currentRevision = revision();
        final UnaryOperator<MockHttpServletRequestBuilder> unscoped = asService(ENGINE, COPY_SCOPE);
        final UnaryOperator<MockHttpServletRequestBuilder> malformed = request -> asService(ENGINE, COPY_SCOPE)
                .apply(request).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .param(OrganizationGuard.ORGANIZATION_PARAM, "invalid");

        copy(unscoped, sourceChallenge, currentRevision, destination, target)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-required"));
        copy(malformed, sourceChallenge, currentRevision, destination, target)
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.content_copies WHERE new_challenge_id = ?",
                Integer.class, destination)).isZero();
    }

    @Test
    @DisplayName("HU89 - un destino que ya tiene contenido propio no se pisa: 409")
    void aDestinationWithItsOwnContentIsNotOverwritten() throws Exception {
        final UUID destination = newChallenge();
        final JsonNode own = createItem(target.toString(), MULTIPLE_CHOICE.formatted("Propia"));
        compose(target.toString(), destination, Map.of(own.path("item_version_id").asLong(), "100.00"));

        copy(asEngine(), sourceChallenge, revision(), destination, target).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("new_challenge_id: content.copy.destination_taken"));
    }

    @Test
    @DisplayName("HU89 - la copia de otro profesor no aparece en los usos de la pregunta del autor original")
    void anotherProfessorsCopyIsNotAUsageOfTheOriginal() throws Exception {
        copy(asEngine(), sourceChallenge, revision(), newChallenge(), target).andExpect(status().isCreated());

        mvc.perform(asProfessor(author, get(BASE + "/items/" + bankChoice + "/contents"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].challenge_id").value(sourceChallenge.toString()));
        mvc.perform(asProfessor(author, get(BASE + "/items"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.item_id == " + bankChoice + ")].used_in_contents").value(1));
    }

    private UUID newChallenge() {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        return challenge;
    }

    private String revision() throws Exception {
        return marketplace.describe(sourceChallenge).sourceRevision();
    }

    private ResultActions copy(final UnaryOperator<MockHttpServletRequestBuilder> caller,
                               final UUID source, final String revision, final UUID destination,
                               final UUID professor) throws Exception {
        return mvc.perform(caller.apply(post(BASE + "/contents/" + source + "/copy"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"source_revision": "%s", "new_challenge_id": "%s", "target_professor_id": "%s"}
                        """.formatted(revision, destination, professor)));
    }

    /** Edita la copia de la primera pregunta del contenido original, como su autor. */
    private void editSourceQuestion(final String statement) throws Exception {
        final long copyItem = jdbc.queryForObject("SELECT v.item_id FROM teoricos.content_items ci "
                + "JOIN teoricos.item_versions v ON v.id = ci.item_version_id "
                + "WHERE ci.content_id = ? AND ci.item_order = 1", Long.class, sourceContent);
        mvc.perform(asProfessor(author, put(BASE + "/items/" + copyItem)).contentType(MediaType.APPLICATION_JSON)
                .content(MULTIPLE_CHOICE.formatted(statement))).andExpect(status().isOk());
    }

    private void updatePoints(final String first, final String second) throws Exception {
        final List<Long> versions = jdbc.queryForList("SELECT item_version_id FROM teoricos.content_items "
                + "WHERE content_id = ? ORDER BY item_order", Long.class, sourceContent);
        mvc.perform(asProfessor(author, put(BASE + "/contents/" + sourceContent + "/points"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"items": [{"item_version_id": %d, "points": %s}, {"item_version_id": %d, "points": %s}]}
                        """.formatted(versions.get(0), first, versions.get(1), second)))
                .andExpect(status().isOk());
    }

    private JsonNode createItem(final String professor, final String body) throws Exception {
        final String response = mvc.perform(asProfessor(professor, post(BASE + "/items"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(response);
    }

    private UUID compose(final String professor, final UUID challenge, final Map<Long, String> pointsByVersion)
            throws Exception {
        final List<String> items = new ArrayList<>();
        int order = 1;
        for (final Map.Entry<Long, String> entry : pointsByVersion.entrySet().stream()
                .sorted(Map.Entry.<Long, String>comparingByValue().reversed()).toList()) {
            items.add("{\"item_version_id\": %d, \"order\": %d, \"points\": %s}"
                    .formatted(entry.getKey(), order++, entry.getValue()));
        }
        final String response = mvc.perform(asProfessor(professor, post(BASE + "/contents"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\": \"%s\", \"items\": [%s]}"
                                .formatted(challenge, String.join(", ", items))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(response).path("content_id").asString());
    }

    private static UnaryOperator<MockHttpServletRequestBuilder> asEngine() {
        return request -> TestOrganizations.withPrimaryScope(asService(ENGINE, COPY_SCOPE).apply(request));
    }

    private static MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return asEngine().apply(request);
    }

    private static UnaryOperator<MockHttpServletRequestBuilder> asService(final String serviceId,
                                                                                             final String scopes) {
        return request -> request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, serviceId)
                .header(IdentityHeaders.SERVICE_SCOPES, scopes);
    }

    private static MockHttpServletRequestBuilder asProfessor(final String id,
                                                             final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, id).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
