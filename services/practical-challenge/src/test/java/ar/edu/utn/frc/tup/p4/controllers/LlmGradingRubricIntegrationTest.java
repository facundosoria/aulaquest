package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.LlmGradingVersionService;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"springdoc.show-actuator=false", "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class LlmGradingRubricIntegrationTest {

    private static final String BASE = "/api/practical-challenge";
    private static final String TEACHER = "10000000-0000-4000-8000-000000000020";
    private static final String STUDENT = "10000000-0000-4000-8000-000000000021";
    private static final String VALID = """
            {"criteria":[
              {"criterion_id":"design","label":"Design","description":"Maintainability.","weight":33.33},
              {"criterion_id":"behavior","label":"Behavior","description":"Functional behavior.","weight":66.67}],
             "instruction_sections":[{"section_id":"private_rules","title":"Private rules","content":"SECRET_TEACHER_GUIDANCE"}]}
            """;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PracticalChallengeJpaRepository challenges;
    @Autowired
    private LlmGradingVersionService versions;
    @org.springframework.beans.factory.annotation.Value("${app.api.public-path}")
    private String publicPath;

    @Test
    void openApiDocumentsDistinctAuthoringAndPublicSnakeCaseSchemas() throws Exception {
        mvc.perform(get(publicPath + "/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['" + BASE + "/challenges/{challenge_id}/llm-grading-rubric'].put").exists())
                .andExpect(jsonPath("$.paths['" + BASE + "/challenges/{challenge_id}/llm-grading-rubric/prompt'].get").exists())
                .andExpect(jsonPath("$.paths['" + BASE + "/challenges/{challenge_id}/llm-grading-rubric/prompt/approval'].put").exists())
                .andExpect(jsonPath("$.paths['" + BASE + "/challenges/{challenge_id}/llm-grading-rubric/criteria'].get").exists())
                .andExpect(jsonPath("$.components.schemas.LlmGradingRubricRequest.properties.instruction_sections").exists())
                .andExpect(jsonPath("$.components.schemas.LlmGradingCriteriaResponse.properties.rubric_version_id").exists())
                .andExpect(jsonPath("$.components.schemas.LlmGradingCriteriaResponse.properties.instruction_sections").doesNotExist());
    }

    @Test
    void templateIsEditableWithoutSelectingAnythingAndIsRestrictedToProfessors() throws Exception {
        String challenge = create();
        String template = mvc.perform(get(BASE + "/llm-grading-rubric-template").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.criteria[0].weight").value(70))
                .andExpect(jsonPath("$.instruction_sections.length()").value(3))
                .andExpect(jsonPath("$.rubric_version_id").doesNotExist()).andReturn().getResponse().getContentAsString();
        assertThat(count(challenge)).isZero();
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(template))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rubric_version").value(1));
        mvc.perform(get(BASE + "/llm-grading-rubric-template").headers(user(STUDENT, "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/llm-grading-rubric-template")).andExpect(status().isUnauthorized());
    }

    @Test
    void unconfiguredReadsReturnNoContentWithoutCreatingAnImplicitVersion() throws Exception {
        String challenge = create();
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isNoContent());
        mvc.perform(get(route(challenge) + "/criteria").headers(user(STUDENT, "STUDENT"))).andExpect(status().isNoContent());
        assertThat(count(challenge)).isZero();
        mvc.perform(get(route("missing") + "/criteria").headers(user(STUDENT, "STUDENT"))).andExpect(status().isNotFound());
    }

    @Test
    void creatorCanSaveReadAndRetryExactPrivateConfiguration() throws Exception {
        String challenge = create();
        String first = select(challenge, VALID);
        assertThat(select(challenge, VALID)).isEqualTo(first);
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.challenge_id").value(challenge))
                .andExpect(jsonPath("$.rubric_version").value(1)).andExpect(jsonPath("$.rubric_version_id").isNotEmpty())
                .andExpect(jsonPath("$.criteria[0].weight").value(33.33))
                .andExpect(jsonPath("$.instruction_sections[0].content").value("SECRET_TEACHER_GUIDANCE"));
        assertThat(count(challenge)).isEqualTo(1);
    }

    @Test
    void criteriaAreAvailableBeforeAnyAttemptWithoutLeakingPrivateInstructions() throws Exception {
        String challenge = create();
        select(challenge, VALID);
        String body = mvc.perform(get(route(challenge) + "/criteria").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.criteria.length()").value(2))
                .andExpect(jsonPath("$.criteria[0].criterion_id").value("design"))
                .andExpect(jsonPath("$.instruction_sections").doesNotExist())
                .andExpect(jsonPath("$.prompt_template_version").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("SECRET_TEACHER_GUIDANCE", "private_rules", "instructionSections");
        mvc.perform(get(route(challenge) + "/criteria")).andExpect(status().isUnauthorized());
    }

    @Test
    void studentsCannotReadPrivateConfigurationOrWriteAndForeignProfessorsCannotReadOrEdit() throws Exception {
        String challenge = create();
        select(challenge, VALID);
        mvc.perform(get(route(challenge)).headers(user(STUDENT, "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(put(route(challenge)).headers(user(STUDENT, "STUDENT")).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isForbidden());
        mvc.perform(get(route(challenge)).headers(user("10000000-0000-4000-8000-000000000022", "PROFESSOR"))).andExpect(status().isNotFound());
        mvc.perform(get(route(challenge) + "/criteria").headers(user("10000000-0000-4000-8000-000000000022", "PROFESSOR"))).andExpect(status().isNotFound());
        mvc.perform(put(route(challenge)).headers(user("10000000-0000-4000-8000-000000000022", "PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isNotFound());
        assertThat(count(challenge)).isEqualTo(1);
    }

    @Test
    void privateInstructionsCanBeClearedOnlyWithAnExplicitEmptyCollection() throws Exception {
        String challenge = create();
        select(challenge, VALID);
        String cleared = VALID.replace("[{\"section_id\":\"private_rules\",\"title\":\"Private rules\",\"content\":\"SECRET_TEACHER_GUIDANCE\"}]", "[]");
        select(challenge, cleared);

        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rubric_version").value(2))
                .andExpect(jsonPath("$.instruction_sections.length()").value(0));
    }

    @Test
    void invalidContentIsRejectedWithProblemDetailsWithoutPersistingOrEchoingPrivateText() throws Exception {
        String challenge = create();
        String[] invalid = {"{}", "{\"criteria\":null,\"instruction_sections\":[]}",
                VALID.replace("33.33", "33.32"), VALID.replace("33.33", "-1"), VALID.replace("66.67", "101"),
                VALID.replace("\"design\"", "\"behavior\""), VALID.replace("\"Design\"", "\" \""),
                VALID.replace("\"Maintainability.\"", "null"), VALID.replace("\"content\"", "\"privateContent\""),
                VALID.replace("\"instruction_sections\"", "\"instructionSections\""),
                VALID.replace("\"criterion_id\"", "\"criterionId\"")};
        for (String body : invalid) {
            String error = mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andReturn().getResponse().getContentAsString();
            assertThat(error).doesNotContain("SECRET_TEACHER_GUIDANCE");
        }
        assertThat(count(challenge)).isZero();
    }

    @Test
    void attemptCriteriaKeepTheirPinnedVersionAfterAnAuthoringEdit() throws Exception {
        String challenge = create();
        String original = select(challenge, VALID);
        selectEvaluator(challenge, "LLM");
        var attempt = versions.persistNewAttempt(AttemptEntity.builder().id(UUID.randomUUID().toString())
                .organizationId(UUID.fromString("7e570000-0000-4000-8000-000000000001"))
                .practicalChallenge(challenges.findByIdWithType(challenge).orElseThrow()).creationDatetime(Instant.now())
                .studentId(STUDENT).courseCohortId("course-1").provisioningStatus(ProvisioningStatus.PROVISIONING).build());
        select(challenge, VALID.replace("33.33", "70").replace("66.67", "30"));
        String versionId = JsonMapper.builder().build().readTree(original).get("rubric_version_id").asText();
        String pinnedRoute = BASE + "/attempts/" + attempt.getId() + "/llm-grading-rubric/criteria";

        mvc.perform(get(pinnedRoute).headers(user(STUDENT, "STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.rubric_version_id").value(versionId)).andExpect(jsonPath("$.criteria[0].weight").value(33.33))
                .andExpect(jsonPath("$.instruction_sections").doesNotExist());
        mvc.perform(get(route(challenge) + "/criteria").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rubric_version").value(2))
                .andExpect(jsonPath("$.criteria[0].weight").value(70));
        mvc.perform(get(pinnedRoute).headers(user("10000000-0000-4000-8000-000000000023", "STUDENT"))).andExpect(status().isNotFound());
    }

    @Test
    void evaluatorSelectionIsExplicitCreatorOnlyAndNeverImpliedByRubricContent() throws Exception {
        String challenge = create();
        assertThat(evaluatorRoute(challenge)).isEqualTo("INTERNAL");
        select(challenge, VALID);
        assertThat(evaluatorRoute(challenge)).isEqualTo("INTERNAL");
        mvc.perform(put(evaluatorRoutePath(challenge)).headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"evaluator\":\"LLM\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(evaluatorRoutePath(challenge)).headers(user("10000000-0000-4000-8000-000000000022", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"evaluator\":\"LLM\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(put(evaluatorRoutePath(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"evaluator\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(evaluatorRoutePath(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"LLM\"}"))
                .andExpect(status().isBadRequest());
        assertThat(versions.currentEvaluator(challenge))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
    }

    @Test
    void llmCannotBeSelectedWithoutConfiguredContentAndNeverCallsAModel() throws Exception {
        String challenge = create();
        mvc.perform(put(evaluatorRoutePath(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"evaluator\":\"LLM\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertThat(versions.currentEvaluator(challenge))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
        select(challenge, VALID);
        assertThat(evaluatorRoute(challenge)).isEqualTo("INTERNAL");
        mvc.perform(put(evaluatorRoutePath(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"evaluator\":\"LLM\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED"));
        approve(challenge);
        mvc.perform(put(evaluatorRoutePath(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"evaluator\":\"LLM\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.evaluator").value("LLM"))
                .andExpect(jsonPath("$.challenge_id").value(challenge));
        assertThat(evaluatorRoute(challenge)).isEqualTo("LLM");
    }

    private String evaluatorRoutePath(String challenge) {
        return BASE + "/challenges/" + challenge + "/llm-grading-evaluator";
    }

    private String evaluatorRoute(String challenge) throws Exception {
        return mvc.perform(get(evaluatorRoutePath(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()
                .replaceAll(".*\"evaluator\":\"([A-Z]+)\".*", "$1");
    }

    @Test
    void anAttemptCreatedBeforeConfigurationStillHasNoRubricAfterATeacherAddsOne() throws Exception {
        String challenge = create();
        var attempt = versions.persistNewAttempt(AttemptEntity.builder().id(UUID.randomUUID().toString())
                .organizationId(UUID.fromString("7e570000-0000-4000-8000-000000000001"))
                .practicalChallenge(challenges.findByIdWithType(challenge).orElseThrow()).creationDatetime(Instant.now())
                .studentId(STUDENT).courseCohortId("course-1").provisioningStatus(ProvisioningStatus.PROVISIONING).build());
        select(challenge, VALID);

        mvc.perform(get(BASE + "/attempts/" + attempt.getId() + "/llm-grading-rubric/criteria").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isNoContent());
    }

    private String create() throws Exception {
        String id = UUID.randomUUID().toString();
        String body = "{\"challenge_id\":\"" + id + "\",\"title\":\"LLM rubric exercise\","
                + "\"statement\":\"Print the answer\",\"difficulty\":\"BASIC\","
                + "\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\",\"language\":\"JAVA\",\"course_id\":\"course-1\"}";
        mvc.perform(post(BASE + "/challenges").headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mvc, id);
        return id;
    }

    private String select(String id, String body) throws Exception {
        return mvc.perform(put(route(id)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void selectEvaluator(String id, String evaluator) throws Exception {
        if ("LLM".equals(evaluator)) {
            approve(id);
        }
        mvc.perform(put(BASE + "/challenges/" + id + "/llm-grading-evaluator").headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"evaluator\":\"" + evaluator + "\"}"))
                .andExpect(status().isOk());
    }

    private String approve(String challenge) throws Exception {
        var preview = mvc.perform(get(route(challenge) + "/prompt").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        var tree = JsonMapper.builder().build().readTree(preview);
        return mvc.perform(put(route(challenge) + "/prompt/approval").headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rubric_version_id\":\""
                                + tree.get("rubric_version_id").asText() + "\",\"preview_sha256\":\""
                                + tree.get("preview_sha256").asText() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approval_status").value("APPROVED"))
                .andExpect(jsonPath("$.approved_by").value(TEACHER))
                .andExpect(jsonPath("$.approved_at").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void previewAndApprovalAreCreatorOnlyIdempotentAndNeverLeakToStudentCriteria() throws Exception {
        String challenge = create();
        mvc.perform(get(route(challenge) + "/prompt").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isNoContent());
        select(challenge, VALID);
        String approval = approve(challenge);
        assertThat(approve(challenge)).isEqualTo(approval);
        assertThat(approval).contains("SECRET_TEACHER_GUIDANCE", "{{attempt.file_content}}", "output_schema_json");
        for (String suffix : new String[]{"/prompt", "/prompt/approval"}) {
            var request = suffix.endsWith("approval") ? put(route(challenge) + suffix)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"rubric_version_id\":\""
                    + UUID.randomUUID() + "\",\"preview_sha256\":\"" + "0".repeat(64) + "\"}") : get(route(challenge) + suffix);
            mvc.perform(request).andExpect(status().isUnauthorized());
            mvc.perform(request.headers(user(STUDENT, "STUDENT"))).andExpect(status().isForbidden());
        }
        mvc.perform(get(route(challenge) + "/prompt").headers(user("10000000-0000-4000-8000-000000000022", "PROFESSOR")))
                .andExpect(status().isNotFound());
        String student = mvc.perform(get(route(challenge) + "/criteria").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(student).doesNotContain("SECRET_TEACHER_GUIDANCE", "system_instructions", "approved_by", "preview_sha256");
    }

    @Test
    void malformedAndStaleApprovalsReturnSafeProblems() throws Exception {
        String challenge = create();
        select(challenge, VALID);
        String preview = mvc.perform(get(route(challenge) + "/prompt").headers(user(TEACHER, "PROFESSOR")))
                .andReturn().getResponse().getContentAsString();
        var tree = JsonMapper.builder().build().readTree(preview);
        String request = "{\"rubric_version_id\":\"" + tree.get("rubric_version_id").asText()
                + "\",\"preview_sha256\":\"" + tree.get("preview_sha256").asText() + "\"}";
        mvc.perform(put(route(challenge) + "/prompt/approval").headers(user("10000000-0000-4000-8000-000000000022", "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isNotFound());
        for (String invalid : new String[]{"{}", "{\"rubric_version_id\":null,\"preview_sha256\":null}",
                request.replace(tree.get("preview_sha256").asText(), "invalid"),
                request.replace("rubric_version_id", "rubricVersionId")}) {
            mvc.perform(put(route(challenge) + "/prompt/approval").headers(user(TEACHER, "PROFESSOR"))
                    .contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        }
        select(challenge, VALID.replace("SECRET_TEACHER_GUIDANCE", "NEW_PRIVATE_GUIDANCE"));
        String problem = mvc.perform(put(route(challenge) + "/prompt/approval").headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();
        assertThat(problem).doesNotContain("SECRET_TEACHER_GUIDANCE", "NEW_PRIVATE_GUIDANCE");
    }

    private int count(String challengeId) {
        return jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=?", Integer.class, challengeId);
    }

    private static String route(String challengeId) {
        return BASE + "/challenges/" + challengeId + "/llm-grading-rubric";
    }

    private static HttpHeaders user(String id, String role) {
        var headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }
}
