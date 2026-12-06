package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanTemplateJpaRepository;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.GradingPlanTemplateService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real security, HTTP serialization and persistence of the professor-owned grading plan templates. */
@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false"})
@AutoConfigureMockMvc
class GradingPlanTemplateIntegrationTest {
    private static final String BASE = "/api/practical-challenge/grading-plan-templates";
    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DOCUMENT = """
            {"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"tests","source":"DETERMINISTIC","ref_type":"DIMENSION","ref_id":"CORRECTNESS",
               "weight":50,"priority":100,"minimum":60,"configuration":{}},
              {"item_id":"short_functions","source":"DETERMINISTIC","ref_type":"CATALOG_CRITERION",
               "ref_id":"short_functions","weight":20,"priority":50,"minimum":null,"configuration":{"params":{}}},
              {"item_id":"design","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"design",
               "weight":20,"priority":30,"minimum":70,"configuration":{"label":"Design","description":"Assess cohesion."}},
              {"item_id":"clarity","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"clarity",
               "weight":10,"priority":10,"minimum":null,"configuration":{"label":"Clarity","description":"Assess naming."}}
            ],"instruction_sections":[{"section_id":"guidance","title":"Guidance","content":"PRIVATE_TEMPLATE_GUIDANCE"}]}
            """;
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private PracticalChallengeCatalog catalog;
    @Autowired private GradingPlanTemplateJpaRepository templates;
    @Value("${app.api.public-path}") private String publicPath;

    @Test
    void savesListsUpdatesAndDeletesATemplateWithTheSnakeCaseContract() throws Exception {
        String owner = professor();
        String created = mvc.perform(post(BASE).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("  Algorithms - java  ", DOCUMENT)))
                .andExpect(status().isCreated()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.name").value("Algorithms - java"))
                .andExpect(jsonPath("$.language").value("JAVA"))
                .andExpect(jsonPath("$.created_at").value(org.hamcrest.Matchers.endsWith("Z")))
                .andExpect(jsonPath("$.updated_at").value(org.hamcrest.Matchers.endsWith("Z")))
                .andReturn().getResponse().getContentAsString();
        JsonNode tree = JSON.readTree(created);
        String id = tree.path("template_id").asText();
        assertThat(UUID.fromString(id)).isNotNull();
        // The stored document is the normalized one: defaults are filled in and numbers get two decimals.
        assertThat(tree.at("/document/items/1/configuration/params/max_statements").isNumber()).isTrue();
        assertThat(tree.at("/document/passing_threshold").decimalValue()).isEqualByComparingTo("70.00");
        assertThat(tree.at("/document/instruction_sections/0/content").asText()).isEqualTo("PRIVATE_TEMPLATE_GUIDANCE");

        String listed = mvc.perform(get(BASE).headers(user(owner, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(JSON.readTree(listed).get(0)).isEqualTo(tree);

        String updated = mvc.perform(put(BASE + "/" + id).headers(user(owner, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Renamed", DOCUMENT.replace("\"priority\":30", "\"priority\":200"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.template_id").value(id))
                .andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.document.items[2].priority").value(200))
                .andReturn().getResponse().getContentAsString();
        assertThat(JSON.readTree(updated).path("created_at")).isEqualTo(tree.path("created_at"));
        assertThat(Instant.parse(JSON.readTree(updated).path("updated_at").asText()))
                .isAfter(Instant.parse(tree.path("updated_at").asText()));
        assertThat(rows(owner)).isEqualTo(1);

        mvc.perform(delete(BASE + "/" + id).headers(user(owner, "PROFESSOR"))).andExpect(status().isNoContent());
        mvc.perform(get(BASE).headers(user(owner, "PROFESSOR"))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(delete(BASE + "/" + id).headers(user(owner, "PROFESSOR"))).andExpect(status().isNotFound());
        assertThat(rows(owner)).isZero();
    }

    @Test
    void listsNewestUpdatedFirstAndFiltersByLanguageIgnoringCase() throws Exception {
        String owner = professor();
        String first = create(owner, "First", DOCUMENT);
        String second = create(owner, "Second", DOCUMENT);
        // Consecutive requests can share a clock tick; give this ordering fixture distinct dates.
        jdbc.update("UPDATE grading_plan_templates SET created_at = ?, updated_at = ? WHERE template_id = ?",
                Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2020-01-01T00:00:00Z"), UUID.fromString(first));
        jdbc.update("UPDATE grading_plan_templates SET created_at = ?, updated_at = ? WHERE template_id = ?",
                Instant.parse("2020-01-02T00:00:00Z"), Instant.parse("2020-01-02T00:00:00Z"), UUID.fromString(second));
        // A document of another language, written straight to storage to prove the filter.
        jdbc.update("insert into grading_plan_templates (template_id,owner_professor_id,name,language,document_content,"
                + "created_at,updated_at) values (?,?,?,?,?,now(),now())", UUID.randomUUID(), owner, "Queries", "SQL",
                DOCUMENT.replace("\"JAVA\"", "\"SQL\""));
        mvc.perform(get(BASE).headers(user(owner, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get(BASE).param("language", "java").headers(user(owner, "PROFESSOR")))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].template_id").value(second))
                .andExpect(jsonPath("$[1].template_id").value(first));
        mvc.perform(put(BASE + "/" + first).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(body("First", DOCUMENT))).andExpect(status().isOk());
        mvc.perform(get(BASE).param("language", "JAVA").headers(user(owner, "PROFESSOR")))
                .andExpect(jsonPath("$[0].template_id").value(first))
                .andExpect(jsonPath("$[1].template_id").value(second));
        mvc.perform(get(BASE).param("language", "Sql").headers(user(owner, "PROFESSOR")))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Queries"))
                .andExpect(jsonPath("$[0].language").value("SQL"));
        mvc.perform(get(BASE).param("language", "TYPESCRIPT").headers(user(owner, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        for (String unknown : List.of("COBOL", "", "  ")) {
            mvc.perform(get(BASE).param("language", unknown).headers(user(owner, "PROFESSOR")))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void namesAreUniquePerProfessorIgnoringCaseAndSharedAcrossProfessors() throws Exception {
        String owner = professor();
        String other = professor();
        String id = create(owner, "Algorithms", DOCUMENT);
        for (String duplicate : List.of("Algorithms", "ALGORITHMS", "  algorithms  ")) {
            mvc.perform(post(BASE).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                            .content(body(duplicate, DOCUMENT)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("already have")));
        }
        assertThat(rows(owner)).isEqualTo(1);

        // Another professor may use the same name, in any case.
        String otherId = create(other, "ALGORITHMS", DOCUMENT);
        assertThat(otherId).isNotEqualTo(id);

        // Renaming: to the template's own name (even in another case) is fine, to a sibling's name is not.
        String sibling = create(owner, "Sibling", DOCUMENT);
        mvc.perform(put(BASE + "/" + id).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(body("ALGORITHMS", DOCUMENT))).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("ALGORITHMS"));
        mvc.perform(put(BASE + "/" + sibling).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(body("algorithms", DOCUMENT))).andExpect(status().isBadRequest());
        mvc.perform(get(BASE).headers(user(owner, "PROFESSOR")).param("language", "JAVA"))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void aProfessorKeepsAtMostFiftyTemplates() throws Exception {
        String owner = professor();
        String last = null;
        for (int index = 0; index < GradingPlanTemplateService.MAX_TEMPLATES_PER_PROFESSOR; index++) {
            last = create(owner, "Template " + index, DOCUMENT);
        }
        mvc.perform(post(BASE).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("One too many", DOCUMENT)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("at most 50")));
        assertThat(rows(owner)).isEqualTo(50);
        // The cap is per professor and deleting one frees a slot.
        create(professor(), "Anything", DOCUMENT);
        mvc.perform(delete(BASE + "/" + last).headers(user(owner, "PROFESSOR"))).andExpect(status().isNoContent());
        create(owner, "One too many", DOCUMENT);
        assertThat(rows(owner)).isEqualTo(50);
    }

    @Test
    void invalidDocumentsAnswerLikeAPlanSaveAndStoreNothing() throws Exception {
        String owner = professor();
        String challenge = challenge(owner);
        List<String> invalid = List.of(
                DOCUMENT.replace("\"weight\":10", "\"weight\":11"),
                DOCUMENT.replace("\"item_id\":\"clarity\"", "\"item_id\":\"design\""),
                DOCUMENT.replace("\"language\":\"JAVA\"", "\"language\":\"COBOL\""),
                DOCUMENT.replace("\"description\":\"Assess naming.\"", "\"description\":null"),
                DOCUMENT.replace("\"description\":\"Assess naming.\"", "\"description\":\"\""),
                DOCUMENT.replace("\"ref_id\":\"short_functions\"", "\"ref_id\":\"unknown\""),
                DOCUMENT.replace("\"params\":{}", "\"params\":{\"max_statements\":-1}"),
                DOCUMENT.replace("\"priority\":30", "\"priority\":0"),
                DOCUMENT.replace("\"minimum\":70", "\"minimum\":101"),
                DOCUMENT.replace("\"language\":\"JAVA\"", "\"language\":\"SQL\""),
                DOCUMENT.replace("\"schema_version\":1", "\"schema_version\":2"),
                DOCUMENT.replaceAll("(?s)\"items\":\\[.*\\],\"instruction_sections\"","\"items\":[],\"instruction_sections\""));
        for (String document : invalid) {
            var save = mvc.perform(put("/api/practical-challenge/challenges/" + challenge + "/grading-plan")
                            .headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"expected_candidate_version_id\":null,\"document\":" + document + "}"))
                    .andReturn().getResponse();
            var template = mvc.perform(post(BASE).headers(user(owner, "PROFESSOR"))
                            .contentType(MediaType.APPLICATION_JSON).content(body("Invalid", document)))
                    .andReturn().getResponse();
            assertThat(save.getStatus()).as(document).isGreaterThanOrEqualTo(400);
            assertThat(template.getStatus()).as(document).isEqualTo(save.getStatus());
            JsonNode expected = JSON.readTree(save.getContentAsString());
            JsonNode actual = JSON.readTree(template.getContentAsString());
            assertThat(actual.path("code")).as(document).isEqualTo(expected.path("code"));
            assertThat(actual.path("message")).as(document).isEqualTo(expected.path("message"));
            assertThat(fieldErrors(actual, "document")).as(document).isEqualTo(fieldErrors(expected, "document"));
            assertThat(template.getContentAsString()).doesNotContain("PRIVATE_TEMPLATE_GUIDANCE");
        }
        assertThat(rows(owner)).isZero();
    }

    @Test
    void rejectsMissingBlankOrTooLongNamesAndMissingDocuments() throws Exception {
        String owner = professor();
        String id = create(owner, "Existing", DOCUMENT);
        for (String json : List.of("{\"document\":" + DOCUMENT + "}", body("", DOCUMENT), body("   ", DOCUMENT),
                body("x".repeat(101), DOCUMENT), "{\"name\":\"No document\"}", "{\"name\":\"Null\",\"document\":null}",
                "{}", "not json")) {
            mvc.perform(post(BASE).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                    .content(json)).andExpect(status().isBadRequest());
            mvc.perform(put(BASE + "/" + id).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                    .content(json)).andExpect(status().isBadRequest());
        }
        create(owner, "x".repeat(100), DOCUMENT);
        assertThat(rows(owner)).isEqualTo(2);
        mvc.perform(get(BASE).headers(user(owner, "PROFESSOR"))).andExpect(jsonPath("$[1].name").value("Existing"));
    }

    @Test
    void anotherProfessorCanNeverListReadUpdateDeleteOrDetectMyTemplate() throws Exception {
        String owner = professor();
        String intruder = professor();
        String secret = "Secret-" + UUID.randomUUID();
        String id = create(owner, secret, DOCUMENT);
        String unknown = UUID.randomUUID().toString();
        JsonNode before = JSON.readTree(mvc.perform(get(BASE).headers(user(owner, "PROFESSOR")))
                .andReturn().getResponse().getContentAsString()).get(0);

        var foreignPut = mvc.perform(put(BASE + "/" + id).headers(user(intruder, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("Stolen", DOCUMENT)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        var unknownPut = mvc.perform(put(BASE + "/" + unknown).headers(user(intruder, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("Stolen", DOCUMENT)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        var foreignDelete = mvc.perform(delete(BASE + "/" + id).headers(user(intruder, "PROFESSOR")))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        var unknownDelete = mvc.perform(delete(BASE + "/" + unknown).headers(user(intruder, "PROFESSOR")))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        // Identical answers except the echoed request path and the timestamp.
        for (String field : List.of("status", "code", "message", "title", "errors")) {
            assertThat(JSON.readTree(foreignPut).path(field)).as(field).isEqualTo(JSON.readTree(unknownPut).path(field));
            assertThat(JSON.readTree(foreignDelete).path(field)).as(field)
                    .isEqualTo(JSON.readTree(unknownDelete).path(field));
        }
        assertThat(JSON.readTree(foreignPut).path("code").asText()).isEqualTo("NOT_FOUND");
        assertThat(foreignPut + foreignDelete).doesNotContain(secret);

        for (String query : List.of("", "?language=JAVA")) {
            String listed = mvc.perform(get(BASE + query).headers(user(intruder, "PROFESSOR")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0))
                    .andReturn().getResponse().getContentAsString();
            assertThat(listed).doesNotContain(secret).doesNotContain(id);
        }
        // The same name is free for the intruder, so it does not reveal the owner's template either.
        create(intruder, secret, DOCUMENT);
        // Nothing of the owner's changed: not the name, the document nor the update instant.
        JsonNode after = JSON.readTree(mvc.perform(get(BASE).headers(user(owner, "PROFESSOR")))
                .andExpect(jsonPath("$.length()").value(1)).andReturn().getResponse().getContentAsString()).get(0);
        assertThat(after).isEqualTo(before);
        assertThat(after.path("document")).isEqualTo(before.path("document"));
        assertThat(after.path("updated_at")).isEqualTo(before.path("updated_at"));
        assertThat(rows(owner)).isEqualTo(1);
    }

    @Test
    void requiresAuthenticationAndTheProfessorRole() throws Exception {
        String owner = professor();
        String id = create(owner, "Guarded", DOCUMENT);
        String route = BASE + "/" + id;
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body("Nope", DOCUMENT)))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(route).contentType(MediaType.APPLICATION_JSON).content(body("Nope", DOCUMENT)))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(route)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE).headers(user("student", "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(post(BASE).headers(user("student", "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content(body("Nope", DOCUMENT))).andExpect(status().isForbidden());
        mvc.perform(put(route).headers(user("student", "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content(body("Nope", DOCUMENT))).andExpect(status().isForbidden());
        mvc.perform(delete(route).headers(user("student", "STUDENT"))).andExpect(status().isForbidden());
        assertThat(rows(owner)).isEqualTo(1);
    }

    @Test
    void aTemplateIsOnlyACopyAndNeverTiedToPlanVersions() throws Exception {
        String owner = professor();
        String id = create(owner, "Copy me", DOCUMENT);
        String challenge = challenge(owner);
        String document = JSON.readTree(mvc.perform(get(BASE).headers(user(owner, "PROFESSOR")))
                .andReturn().getResponse().getContentAsString()).get(0).path("document").toString();
        mvc.perform(put("/api/practical-challenge/challenges/" + challenge + "/grading-plan")
                        .headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_candidate_version_id\":null,\"document\":" + document + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.candidate.version").value(1));
        mvc.perform(delete(BASE + "/" + id).headers(user(owner, "PROFESSOR"))).andExpect(status().isNoContent());
        mvc.perform(get("/api/practical-challenge/challenges/" + challenge + "/grading-plan")
                        .headers(user(owner, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.candidate.version").value(1))
                .andExpect(jsonPath("$.candidate.document.items.length()").value(4));
    }

    @Test
    void aDocumentBeyondTheSerializedSizeLimitIsRejectedOnCreateAndUpdateAndStoresNothing() throws Exception {
        String owner = professor();
        String id = create(owner, "Small", DOCUMENT);
        String stored = jdbc.queryForObject("select document_content from grading_plan_templates where template_id = ?",
                String.class, UUID.fromString(id));
        String huge = DOCUMENT.replace("PRIVATE_TEMPLATE_GUIDANCE", "x".repeat(100_000));

        mvc.perform(post(BASE).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Huge", huge)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("too large")));
        mvc.perform(put(BASE + "/" + id).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Small", huge)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("too large")));
        assertThat(rows(owner)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select document_content from grading_plan_templates where template_id = ?",
                String.class, UUID.fromString(id))).isEqualTo(stored);

        // A large but admissible guidance section is still fine.
        String large = DOCUMENT.replace("PRIVATE_TEMPLATE_GUIDANCE", "x".repeat(50_000));
        create(owner, "Large", large);
        mvc.perform(put(BASE + "/" + id).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(body("Small", large))).andExpect(status().isOk());
    }

    @Test
    void anUnreadableStoredDocumentIsSkippedByTheListButCanStillBeOverwrittenAndDeleted() throws Exception {
        String owner = professor();
        String good = create(owner, "Good", DOCUMENT);
        var corrupt = templates.saveAndFlush(new GradingPlanTemplateEntity(owner, "Corrupt", ProgrammingLanguage.JAVA,
                "{\"schema_version\":\"obsolete\",\"items\":"));
        var obsolete = templates.saveAndFlush(new GradingPlanTemplateEntity(owner, "Obsolete", ProgrammingLanguage.JAVA,
                "not json at all"));

        mvc.perform(get(BASE).headers(user(owner, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].template_id").value(good));
        mvc.perform(get(BASE).param("language", "java").headers(user(owner, "PROFESSOR")))
                .andExpect(jsonPath("$.length()").value(1));

        // The bad rows can be repaired by an overwrite...
        mvc.perform(put(BASE + "/" + corrupt.getId()).headers(user(owner, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("Repaired", DOCUMENT)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Repaired"));
        mvc.perform(get(BASE).headers(user(owner, "PROFESSOR"))).andExpect(jsonPath("$.length()").value(2));
        // ...or removed by id.
        mvc.perform(delete(BASE + "/" + obsolete.getId()).headers(user(owner, "PROFESSOR")))
                .andExpect(status().isNoContent());
        assertThat(rows(owner)).isEqualTo(2);
    }

    @Test
    void swaggerPublishesTheTemplateContractInSnakeCase() throws Exception {
        String schemas = "$.components.schemas.";
        mvc.perform(get(publicPath + "/v3/api-docs").headers(user(professor(), "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['" + BASE + "'].get").exists())
                .andExpect(jsonPath("$.paths['" + BASE + "'].post").exists())
                .andExpect(jsonPath("$.paths['" + BASE + "/{template_id}'].put").exists())
                .andExpect(jsonPath("$.paths['" + BASE + "/{template_id}'].delete").exists())
                .andExpect(jsonPath(schemas + "GradingPlanTemplate.properties.template_id").exists())
                .andExpect(jsonPath(schemas + "GradingPlanTemplate.properties.created_at").exists())
                .andExpect(jsonPath(schemas + "GradingPlanTemplateWriteRequest.properties.document").exists());
    }

    private String create(String owner, String name, String document) throws Exception {
        return JSON.readTree(mvc.perform(post(BASE).headers(user(owner, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(name, document)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("template_id").asText();
    }

    private String challenge(String owner) {
        var type = catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
        return challenges.saveAndFlush(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                .challengeType(type).userCreatorId(owner).statement("Solve the exercise.")
                .organizationId(UUID.fromString(ORGANIZATION_ID))
                .repositoryUrl("local://grading-plan-template-fixture").versionCommitSha("a".repeat(40))
                .creationDatetime(Instant.now()).version(1).build()).getId();
    }

    private int rows(String owner) {
        return jdbc.queryForObject("select count(*) from grading_plan_templates where owner_professor_id = ?",
                Integer.class, owner);
    }

    /** Field-level errors, with the path prefix a plan save puts on the document normalized away. */
    private static List<String> fieldErrors(JsonNode problem, String prefix) {
        List<String> fields = new java.util.ArrayList<>();
        for (JsonNode error : problem.path("errors")) {
            fields.add(error.path("field").asText().replaceFirst("^" + prefix + "\\.?", "") + "|"
                    + error.path("code").asText());
        }
        return fields;
    }

    private static String professor() {
        return UUID.randomUUID().toString();
    }

    private static String body(String name, String document) {
        return "{\"name\":" + JSON.writeValueAsString(name) + ",\"document\":" + document + "}";
    }

    private static HttpHeaders user(String identity, String role) {
        var headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, identity);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }
}
