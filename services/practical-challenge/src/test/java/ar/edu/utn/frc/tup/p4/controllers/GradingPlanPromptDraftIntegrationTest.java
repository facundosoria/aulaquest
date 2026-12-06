package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false"})
@AutoConfigureMockMvc
class GradingPlanPromptDraftIntegrationTest {
    private static final String TEACHER = "5b3d8c1e-2f4a-4c6b-9d7e-0a1b2c3d4e5f";
    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String WITH_AI = """
            {"document":{"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"tests","source":"DETERMINISTIC","ref_type":"DIMENSION","ref_id":"CORRECTNESS",
               "weight":60,"priority":100,"minimum":null,"configuration":{}},
              {"item_id":"design","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"design",
               "weight":40,"priority":30,"minimum":null,
               "configuration":{"label":"Design","description":"Assess DRAFT_COHESION_TEXT."}}
            ],"instruction_sections":[]}}
            """;
    private static final String WITHOUT_AI = """
            {"document":{"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"tests","source":"DETERMINISTIC","ref_type":"DIMENSION","ref_id":"CORRECTNESS",
               "weight":100,"priority":100,"minimum":null,"configuration":{}}
            ],"instruction_sections":[]}}
            """;
    /** Weights that do not total 100: a half-built draft is still previewed, only the criterion text matters. */
    private static final String INCOMPLETE_AI = """
            {"document":{"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"design","source":"NON_DETERMINISTIC","ref_type":"LLM_CRITERION","ref_id":"design",
               "weight":10,"priority":30,"minimum":null,"configuration":%s}
            ],"instruction_sections":[]}}
            """;
    @Autowired private MockMvc mvc;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private PracticalChallengeCatalog catalog;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void rendersThePromptOfEveryAiCriterionOfTheDraftWithTheTextBeingEdited() throws Exception {
        var tree = preview(challenge(), TEACHER, WITH_AI, 200);
        assertThat(tree).hasSize(1);
        assertThat(tree.at("/0/item_id").asText()).isEqualTo("design");
        assertThat(tree.at("/0/editable_instructions").asText()).isNotBlank();
        assertThat(tree.at("/0/default_instructions").asText()).isNotBlank();
    }

    @Test
    void theDraftNeverShowsTheFixedContractTheDataSentOrTheResponseSchema() throws Exception {
        var entry = preview(challenge(), TEACHER, WITH_AI, 200).get(0);
        assertThat(entry.propertyNames()).containsExactlyInAnyOrder("item_id", "editable_instructions",
                "default_instructions");
        assertThat(entry.toString()).doesNotContain("DRAFT_COHESION_TEXT", "Return only the JSON object",
                "Use supplied sandbox aggregates", "Give one integer score");
    }

    @Test
    void anAiCriterionWithoutTextAnswersAValidationErrorNotAServerError() throws Exception {
        for (var configuration : new String[] {"{}", "{\"label\":\"Design\"}", "{\"description\":\"Assess it.\"}",
                "{\"label\":\"  \",\"description\":\"Assess it.\"}",
                "{\"label\":\"Design\",\"description\":\"\"}"}) {
            var response = mvc.perform(post(route(challenge())).headers(user(TEACHER))
                    .contentType(MediaType.APPLICATION_JSON).content(INCOMPLETE_AI.formatted(configuration)))
                    .andReturn().getResponse();
            assertThat(response.getStatus()).as(configuration + " -> " + response.getContentAsString()).isEqualTo(400);
        }
    }

    @Test
    void aHalfBuiltDraftWhoseWeightsDoNotTotalOneHundredIsStillPreviewed() throws Exception {
        var tree = preview(challenge(), TEACHER,
                INCOMPLETE_AI.formatted("{\"label\":\"Design\",\"description\":\"Assess cohesion.\"}"), 200);
        assertThat(tree).hasSize(1);
        assertThat(tree.at("/0/item_id").asText()).isEqualTo("design");
    }

    @Test
    void theEditableRulesAreOnlyThePartTheTeacherMayWriteAndTheContractFollowsTheirText() throws Exception {
        var plain = preview(challenge(), TEACHER, WITH_AI, 200).get(0);
        assertThat(plain.path("editable_instructions").asText()).isEqualTo(plain.path("default_instructions").asText())
                .startsWith("You evaluate repository programming solutions")
                .doesNotContain("Return only the JSON object", "Use supplied sandbox aggregates", "Give one integer score");

        var custom = preview(challenge(), TEACHER,
                WITH_AI.replace("\"instruction_sections\":[]", "\"prompt_instructions\":\"My own rules.\",\"instruction_sections\":[]"), 200).get(0);
        assertThat(custom.path("editable_instructions").asText()).isEqualTo("My own rules.");
        assertThat(custom.path("default_instructions").asText()).isEqualTo(plain.path("default_instructions").asText());
    }

    @Test
    void restoringTheDefaultRulesRendersTheSamePromptAsOmittingThem() throws Exception {
        var omitted = preview(challenge(), TEACHER, WITH_AI, 200).get(0);
        String platform = omitted.path("default_instructions").asText();
        // The editor sends the default text back with CRLF line breaks and outer blanks; the plan stores nothing for it.
        for (String restored : new String[] {platform, "  \r\n" + platform.replace("\n", "\r\n") + "\r\n  ", "   "}) {
            var body = WITH_AI.replace("\"instruction_sections\":[]",
                    "\"prompt_instructions\":" + JSON.writeValueAsString(restored) + ",\"instruction_sections\":[]");
            var explicit = preview(challenge(), TEACHER, body, 200).get(0);
            assertThat(explicit.path("editable_instructions").asText()).isEqualTo(platform);
        }
    }

    @Test
    void aDraftWithoutAiCriteriaHasNoPrompts() throws Exception {
        assertThat(preview(challenge(), TEACHER, WITHOUT_AI, 200)).isEmpty();
    }

    @Test
    void anotherProfessorDoesNotSeeThatTheChallengeExists() throws Exception {
        mvc.perform(post(route(challenge())).headers(user(UUID.randomUUID().toString()))
                .contentType(MediaType.APPLICATION_JSON).content(WITH_AI)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnIncompleteBody() throws Exception {
        mvc.perform(post(route(challenge())).headers(user(TEACHER))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void aStudentCannotPreviewAndNothingIsWritten() throws Exception {
        var id = challenge();
        var before = rows();
        var headers = user(TEACHER);
        headers.set(IdentityHeaders.USER_ROLES, "STUDENT");
        mvc.perform(post(route(id)).headers(headers).contentType(MediaType.APPLICATION_JSON).content(WITH_AI))
                .andExpect(status().isForbidden());
        preview(id, TEACHER, WITH_AI, 200);
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void theAnswerIsNeverCached() throws Exception {
        mvc.perform(post(route(challenge())).headers(user(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                .content(WITH_AI)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
    }

    private long rows() {
        return jdbc.queryForObject("select (select count(*) from grading_plan_versions)"
                + " + (select count(*) from llm_grading_versions) + (select count(*) from llm_grading_prompt_approvals)",
                Long.class);
    }

    private JsonNode preview(String challenge, String identity, String body, int expected) throws Exception {
        var response = mvc.perform(post(route(challenge)).headers(user(identity))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expected);
        return JSON.readTree(response.getContentAsString());
    }

    private String challenge() {
        var type = catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
        return challenges.saveAndFlush(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                .challengeType(type).userCreatorId(TEACHER).statement("Solve the exercise.")
                .organizationId(UUID.fromString(ORGANIZATION_ID))
                .repositoryUrl("local://grading-plan-prompt-draft-fixture").versionCommitSha("a".repeat(40))
                .creationDatetime(Instant.now()).version(1).build()).getId();
    }

    private static String route(String challenge) {
        return "/api/practical-challenge/challenges/" + challenge + "/grading-plan/prompt-previews";
    }

    private static HttpHeaders user(String identity) {
        var headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, identity);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        return headers;
    }
}
