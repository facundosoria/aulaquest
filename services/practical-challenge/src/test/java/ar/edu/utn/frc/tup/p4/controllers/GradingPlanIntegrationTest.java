package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.GradingPlanAuthoringService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanNormalizer;
import ar.edu.utn.frc.tup.p4.services.LlmGradingVersionService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"springdoc.show-actuator=false", "eureka.client.enabled=false",
        "app.engine.grading.recovery.enabled=false"})
@AutoConfigureMockMvc
class GradingPlanIntegrationTest {
    private static final String TEACHER = "10000000-0000-4000-8000-000000000031";
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String OTHER = "10000000-0000-4000-8000-000000000032";
    private static final String STUDENT = "10000000-0000-4000-8000-000000000033";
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
            ],"instruction_sections":[{"section_id":"guidance","title":"Guidance","content":"PRIVATE_PLAN_GUIDANCE"}]}
            """;
    @Autowired private MockMvc mvc;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private PracticalChallengeCatalog catalog;
    @Autowired private GradingPlanAuthoringService authoring;
    @Autowired private GradingPlanVersionJpaRepository versions;
    @Autowired private LlmGradingVersionService legacy;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;

    @Test
    void emptyReadsHaveNoSideEffectsAndNeverSelectAnImplicitPlan() throws Exception {
        String challenge = challenge();
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.candidate").isEmpty()).andExpect(jsonPath("$.active").isEmpty());
        assertThat(count(challenge)).isZero();
    }

    @Test
    void savesRealNormalizedCanonicalVersionsWithoutActivatingOrChangingLegacySelection() throws Exception {
        String challenge = challenge();
        String saved = save(challenge, null, DOCUMENT);
        var tree = JSON.readTree(saved);
        assertThat(tree.path("candidate").path("version").asInt()).isEqualTo(1);
        assertThat(tree.path("active").isNull()).isTrue();
        assertThat(tree.at("/candidate/document/items/1/configuration/params/max_statements").isNumber()).isTrue();
        assertThat(tree.at("/candidate/document/items/2/priority").asInt()).isEqualTo(30);
        assertThat(tree.at("/candidate/document/items/2/minimum").asInt()).isEqualTo(70);
        assertThat(legacy.currentEvaluator(challenge).name()).isEqualTo("INTERNAL");
        assertThat(count(challenge)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_items where plan_version_id=?", Integer.class,
                UUID.fromString(tree.at("/candidate/plan_version_id").asText()))).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=?",
                Integer.class, challenge)).isEqualTo(2);
        assertThat(challenges.findById(challenge).orElseThrow().getLlmGradingVersionId()).isNull();
    }

    @Test
    void equivalentNumbersAndDefaultParametersReuseTheExactCandidateIdentity() throws Exception {
        String challenge = challenge();
        String first = save(challenge, null, DOCUMENT);
        UUID version = version(first);
        String next = save(challenge, version, DOCUMENT.replace("\"passing_threshold\":70", "\"passing_threshold\":70.0"));
        assertThat(next).isEqualTo(first);
        assertThat(count(challenge)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=?",
                Integer.class, challenge)).isEqualTo(2);
    }

    @Test
    void compilationFingerprintIncludesTheCurrentPromptTemplateAndHistoricalCandidatesAreNotMutated() throws Exception {
        String challenge = challenge();
        UUID original = version(save(challenge, null, DOCUMENT));
        var saved = versions.findById(original).orElseThrow();
        assertThat(saved.getContentHash()).isEqualTo(checksum(GradingPlanNormalizer.POLICY_VERSION + "\n"
                + DefaultGradingRubric.PROMPT_TEMPLATE_VERSION + "\n" + saved.getDocumentContent()));

        // A synthetic pre-deployment fixture, not a supported mutation of immutable authoring data.
        String historical = "historical-grading-template";
        jdbc.update("update grading_plan_versions set content_hash=? where plan_version_id=?",
                checksum(GradingPlanNormalizer.POLICY_VERSION + "\n" + historical + "\n" + saved.getDocumentContent()), original);
        jdbc.update("update llm_grading_versions set prompt_template_version=? where practical_challenge_id=?", historical, challenge);
        UUID replacement = version(save(challenge, original, DOCUMENT));
        assertThat(replacement).isNotEqualTo(original);
        assertThat(count(challenge)).isEqualTo(2);
        assertThat(versions.findById(original).orElseThrow().getDocumentContent()).isEqualTo(saved.getDocumentContent());
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=? "
                + "and prompt_template_version=?", Integer.class, challenge, DefaultGradingRubric.PROMPT_TEMPLATE_VERSION)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=? "
                + "and prompt_template_version=?", Integer.class, challenge, historical)).isEqualTo(2);
    }

    @Test
    void editsAllocateImmutableVersionsAndStalePreconditionsCannotOverwriteThem() throws Exception {
        String challenge = challenge();
        UUID original = version(save(challenge, null, DOCUMENT));
        String oldContent = versions.findById(original).orElseThrow().getDocumentContent();
        String edited = save(challenge, original, DOCUMENT.replace("\"priority\":30", "\"priority\":200"));
        assertThat(JSON.readTree(edited).path("candidate").path("version").asInt()).isEqualTo(2);
        assertThat(versions.findById(original).orElseThrow().getDocumentContent()).isEqualTo(oldContent);
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(write(original, DOCUMENT)))
                .andExpect(status().isConflict());
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(write(null, DOCUMENT)))
                .andExpect(status().isConflict());
        assertThat(count(challenge)).isEqualTo(2);
    }

    @Test
    void requiresAuthenticationProfessorRoleAndCreatorBeforePrivateReadsOrWrites() throws Exception {
        String challenge = challenge();
        save(challenge, null, DOCUMENT);
        mvc.perform(get(route(challenge))).andExpect(status().isUnauthorized());
        mvc.perform(get(route(challenge)).headers(user(STUDENT, "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get(route(challenge)).headers(user(OTHER, "PROFESSOR"))).andExpect(status().isNotFound());
        mvc.perform(put(route(challenge)).headers(user(OTHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(write(null, DOCUMENT)))
                .andExpect(status().isNotFound());
        mvc.perform(put(route(challenge)).headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON).content(write(null, DOCUMENT)))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsInvalidWeightsReferencesParametersAndLanguageWithoutPartialRowsOrPrivateErrors() throws Exception {
        String challenge = challenge();
        for (String document : List.of(DOCUMENT.replace("\"weight\":10", "\"weight\":11"),
                DOCUMENT.replace("\"ref_id\":\"short_functions\"", "\"ref_id\":\"unknown\""),
                DOCUMENT.replace("\"params\":{}", "\"params\":{\"max_statements\":-1}"),
                DOCUMENT.replace("\"priority\":30", "\"priority\":0"),
                DOCUMENT.replace("\"minimum\":70", "\"minimum\":101"),
                DOCUMENT.replace("\"language\":\"JAVA\"", "\"language\":\"SQL\""),
                DOCUMENT.replace("\"ref_type\":\"LLM_CRITERION\"", "\"ref_type\":\"DIMENSION\""),
                DOCUMENT.replace("\"ref_id\":\"design\"", "\"ref_id\":\"tests\""))) {
            var error = mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                            .contentType(MediaType.APPLICATION_JSON).content(write(null, document)))
                    .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
            assertThat(error).doesNotContain("PRIVATE_PLAN_GUIDANCE");
        }
        assertThat(count(challenge)).isZero();
    }

    @Test
    void outerRollbackRemovesTheVersionDerivedItemsAndCandidateTogether() {
        String challenge = challenge();
        var request = JSON.readValue(write(null, DOCUMENT), GradingPlanViews.WriteRequest.class);
        try (var identity = TestRequestIdentity.user(TEACHER, "PROFESSOR", ORGANIZATION)) {
            assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                authoring.save(challenge, TEACHER, request);
                throw new IllegalStateException("Synthetic rollback");
            })).isInstanceOf(IllegalStateException.class);
        }
        assertThat(count(challenge)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_selections where challenge_id=?",
                Integer.class, challenge)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=?",
                Integer.class, challenge)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from grading_plan_llm_projections where challenge_id=?",
                Integer.class, challenge)).isZero();
    }

    @Test
    void previewsIndependentExactCriteriaAndApprovesThroughExistingAcknowledgementStore() throws Exception {
        String challenge = challenge();
        UUID plan = version(save(challenge, null, DOCUMENT));
        String route = route(challenge) + "/versions/" + plan + "/prompts";
        String previews = mvc.perform(get(route).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$[0].item_id").value("clarity"))
                .andExpect(jsonPath("$[1].item_id").value("design"))
                .andExpect(jsonPath("$[0].prompt.approval_status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        var first = JSON.readTree(previews).get(0).path("prompt");
        var criteria = JSON.readTree(first.path("input_json").asText()).path("criteria");
        assertThat(criteria.size()).isEqualTo(1);
        assertThat(criteria.get(0).path("criterion_id").asText()).isEqualTo("clarity");
        assertThat(criteria.get(0).path("weight").asInt()).isEqualTo(100);
        assertThat(first.path("input_json").asText()).contains("PRIVATE_PLAN_GUIDANCE", "{{attempt.file_content}}");
        String request = JSON.writeValueAsString(java.util.Map.of("rubric_version_id", first.path("rubric_version_id").asText(),
                "preview_sha256", first.path("preview_sha256").asText()));
        String approval = route(challenge) + "/versions/" + plan + "/items/clarity/prompt/approval";
        String approved = mvc.perform(put(approval).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.prompt.approval_status").value("APPROVED"))
                .andReturn().getResponse().getContentAsString();
        String replay = mvc.perform(put(approval).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(replay).isEqualTo(approved);
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_prompt_approvals where llm_grading_version_id=?",
                Integer.class, UUID.fromString(first.path("rubric_version_id").asText()))).isEqualTo(1);
        assertThat(legacy.currentEvaluator(challenge).name()).isEqualTo("INTERNAL");
        try (var identity = TestRequestIdentity.user(TEACHER, "PROFESSOR", ORGANIZATION)) {
            assertThat(authoring.read(challenge, TEACHER).active()).isNull();
        }

        UUID policyEdit = version(save(challenge, plan, DOCUMENT.replace("\"priority\":30", "\"priority\":200")));
        String policyPreviews = mvc.perform(get(route(challenge) + "/versions/" + policyEdit + "/prompts")
                        .headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].prompt.approval_status").value("APPROVED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JSON.readTree(policyPreviews).get(0).path("prompt").path("rubric_version_id").asText())
                .isEqualTo(first.path("rubric_version_id").asText());
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=?",
                Integer.class, challenge)).isEqualTo(2);
        UUID edited = version(save(challenge, policyEdit, DOCUMENT.replace("Assess naming.", "Assess meaningful names.")));
        mvc.perform(get(route(challenge) + "/versions/" + edited + "/prompts").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].prompt.approval_status").value("PENDING"));
        mvc.perform(get(route).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].prompt.approval_status").value("APPROVED"));
        mvc.perform(put(route(challenge) + "/versions/" + edited + "/items/clarity/prompt/approval")
                        .headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isConflict());
    }

    @Test
    void aTeacherWrittenPromptReplacesTheBaseRulesAndNeedsItsOwnApproval() throws Exception {
        String challenge = challenge();
        String custom = "CUSTOM_RULES grade only the supplied criteria.";
        String withCustom = DOCUMENT.replace("\"instruction_sections\"", "\"prompt_instructions\":\"" + custom + "\",\"instruction_sections\"");
        UUID plain = version(save(challenge, null, DOCUMENT));
        var plainPrompt = JSON.readTree(mvc.perform(get(route(challenge) + "/versions/" + plain + "/prompts")
                .headers(user(TEACHER, "PROFESSOR"))).andReturn().getResponse().getContentAsString()).get(0).path("prompt");
        assertThat(plainPrompt.path("system_instructions").asText()).contains("You evaluate repository programming solutions");

        var saved = save(challenge, plain, withCustom);
        UUID edited = version(saved);
        assertThat(JSON.readTree(saved).at("/candidate/document/prompt_instructions").asText()).isEqualTo(custom);
        var previews = JSON.readTree(mvc.perform(get(route(challenge) + "/versions/" + edited + "/prompts")
                        .headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].prompt.approval_status").value("PENDING"))
                .andReturn().getResponse().getContentAsString());
        for (var preview : previews) {
            var prompt = preview.path("prompt");
            assertThat(prompt.path("system_instructions").asText()).startsWith(custom)
                    .doesNotContain("You evaluate repository programming solutions")
                    .contains("Use supplied sandbox aggregates", "Give one integer score", "Return only the JSON object");
            assertThat(prompt.path("rubric_version_id").asText()).isNotEqualTo(plainPrompt.path("rubric_version_id").asText());
        }
        var first = previews.get(0);
        String request = JSON.writeValueAsString(java.util.Map.of("rubric_version_id", first.path("prompt").path("rubric_version_id").asText(),
                "preview_sha256", first.path("prompt").path("preview_sha256").asText()));
        mvc.perform(put(route(challenge) + "/versions/" + edited + "/items/" + first.path("item_id").asText() + "/prompt/approval")
                        .headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk()).andExpect(jsonPath("$.prompt.approval_status").value("APPROVED"));

        // The same document again is the same candidate, not a new version.
        assertThat(version(save(challenge, edited, withCustom))).isEqualTo(edited);
        // Blank text, or the platform's own text, means "keep the platform's": no custom content is stored.
        UUID back = version(save(challenge, edited, DOCUMENT.replace("\"instruction_sections\"", "\"prompt_instructions\":\"   \",\"instruction_sections\"")));
        assertThat(JSON.readTree(mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andReturn().getResponse().getContentAsString()).at("/candidate/document").has("prompt_instructions")).isFalse();
        assertThat(back).isNotEqualTo(edited);
    }

    @Test
    void customPromptTextBeyondTheLimitIsRejected() throws Exception {
        String challenge = challenge();
        String tooLong = "x".repeat(8001);
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expected_candidate_version_id\":null,\"document\":" + DOCUMENT.replace("\"instruction_sections\"",
                        "\"prompt_instructions\":\"" + tooLong + "\",\"instruction_sections\"") + "}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void privatePromptsRejectOtherOwnersStudentsWrongItemsAndStaleHashes() throws Exception {
        String challenge = challenge();
        UUID plan = version(save(challenge, null, DOCUMENT));
        String route = route(challenge) + "/versions/" + plan + "/prompts";
        mvc.perform(get(route)).andExpect(status().isUnauthorized());
        mvc.perform(get(route).headers(user(STUDENT, "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get(route).headers(user(OTHER, "PROFESSOR"))).andExpect(status().isNotFound());
        mvc.perform(get(route(challenge()) + "/versions/" + plan + "/prompts").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isNotFound());
        String previews = mvc.perform(get(route).headers(user(TEACHER, "PROFESSOR")))
                .andReturn().getResponse().getContentAsString();
        var prompt = JSON.readTree(previews).get(0).path("prompt");
        String request = JSON.writeValueAsString(java.util.Map.of("rubric_version_id", prompt.path("rubric_version_id").asText(),
                "preview_sha256", "0".repeat(64)));
        String approval = route(challenge) + "/versions/" + plan + "/items/clarity/prompt/approval";
        mvc.perform(put(approval).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isConflict());
        mvc.perform(put(approval.replace("/clarity/", "/design/")).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isConflict());
        mvc.perform(put(approval).headers(user(OTHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isNotFound());
        mvc.perform(put(approval).headers(user(STUDENT, "STUDENT")).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isForbidden());
    }

    @Test
    void deterministicOnlyPlanHasNoPromptOrImplicitLlmConfiguration() throws Exception {
        String challenge = challenge();
        var document = JSON.readTree(DOCUMENT).deepCopy();
        var deterministic = JSON.createArrayNode().add(document.path("items").get(0).deepCopy());
        ((tools.jackson.databind.node.ObjectNode) deterministic.get(0)).put("weight", 100);
        ((tools.jackson.databind.node.ObjectNode) document).set("items", deterministic);
        ((tools.jackson.databind.node.ObjectNode) document).set("instruction_sections", JSON.createArrayNode());
        UUID plan = version(save(challenge, null, JSON.writeValueAsString(document)));
        var saved = versions.findById(plan).orElseThrow();
        assertThat(saved.getContentHash()).isEqualTo(checksum(GradingPlanNormalizer.POLICY_VERSION + "\n\n" + saved.getDocumentContent()));
        mvc.perform(get(route(challenge) + "/versions/" + plan + "/prompts").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        assertThat(jdbc.queryForObject("select count(*) from llm_grading_versions where practical_challenge_id=?",
                Integer.class, challenge)).isZero();
    }

    @Test
    void concurrentEditsHaveOneWinnerAndOneConflictRatherThanLosingAnEdit() throws Exception {
        String challenge = challenge();
        UUID first = version(save(challenge, null, DOCUMENT));
        var left = JSON.readValue(write(first, DOCUMENT.replace("\"priority\":30", "\"priority\":31")),
                GradingPlanViews.WriteRequest.class);
        var right = JSON.readValue(write(first, DOCUMENT.replace("\"priority\":30", "\"priority\":32")),
                GradingPlanViews.WriteRequest.class);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var a = workers.submit(() -> { start.await(); return attemptSave(challenge, left); });
            var b = workers.submit(() -> { start.await(); return attemptSave(challenge, right); });
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("SAVED", "CONFLICT");
        }
        assertThat(count(challenge)).isEqualTo(2);
    }

    @Test
    void preloadedSelectionCannotBypassTheConditionalWriteAfterAnotherTransactionEditsIt() throws Exception {
        String challenge = challenge();
        UUID original = version(save(challenge, null, DOCUMENT));
        var next = JSON.readValue(write(original, DOCUMENT.replace("\"priority\":30", "\"priority\":31")),
                GradingPlanViews.WriteRequest.class);
        var stale = JSON.readValue(write(original, DOCUMENT.replace("\"priority\":30", "\"priority\":32")),
                GradingPlanViews.WriteRequest.class);
        try (var identity = TestRequestIdentity.user(TEACHER, "PROFESSOR", ORGANIZATION)) {
            assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                authoring.read(challenge, TEACHER);
                java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try (var asyncIdentity = TestRequestIdentity.user(TEACHER, "PROFESSOR", ORGANIZATION)) {
                        return authoring.save(challenge, TEACHER, next);
                    }
                }).join();
                authoring.save(challenge, TEACHER, stale);
            })).isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException.class);
        }
        assertThat(count(challenge)).isEqualTo(2);
        try (var identity = TestRequestIdentity.user(TEACHER, "PROFESSOR", ORGANIZATION)) {
            assertThat(authoring.read(challenge, TEACHER).candidate().document().items().get(2).priority())
                    .isEqualTo(31);
        }
    }

    @Test
    void savingAPlanWithoutAiCriteriaActivatesItInTheSameTransactionAndResavingIsIdempotent() throws Exception {
        String challenge = challenge();
        String saved = save(challenge, null, deterministicOnly());
        UUID plan = version(saved);
        var tree = JSON.readTree(saved);
        assertThat(tree.at("/active/plan_version_id").asText()).isEqualTo(plan.toString());
        assertThat(tree.path("pending_prompt_item_ids").isEmpty()).isTrue();
        assertThat(activeVersion(challenge)).isEqualTo(plan);

        String again = save(challenge, plan, deterministicOnly().replace("\"passing_threshold\":70", "\"passing_threshold\":70.0"));
        assertThat(again).isEqualTo(saved);
        assertThat(activeVersion(challenge)).isEqualTo(plan);
        assertThat(count(challenge)).isEqualTo(1);
    }

    @Test
    void aPlanWithPendingPromptsStaysCandidateUntilTheLastApprovalActivatesIt() throws Exception {
        String challenge = challenge();
        String saved = save(challenge, null, DOCUMENT);
        UUID plan = version(saved);
        assertThat(JSON.readTree(saved).path("active").isNull()).isTrue();
        assertThat(JSON.readTree(saved).path("pending_prompt_item_ids").toString()).isEqualTo("[\"clarity\",\"design\"]");
        assertThat(activeVersion(challenge)).isNull();

        approve(challenge, plan, "clarity");
        assertThat(activeVersion(challenge)).as("one prompt is still pending").isNull();
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending_prompt_item_ids.length()").value(1))
                .andExpect(jsonPath("$.pending_prompt_item_ids[0]").value("design"))
                .andExpect(jsonPath("$.active").isEmpty());

        approve(challenge, plan, "design");
        assertThat(activeVersion(challenge)).isEqualTo(plan);
        approve(challenge, plan, "design");
        assertThat(activeVersion(challenge)).as("approval replay is idempotent").isEqualTo(plan);
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending_prompt_item_ids").isEmpty())
                .andExpect(jsonPath("$.active.plan_version_id").value(plan.toString()));
    }

    @Test
    void savingWithApprovePromptsApprovesEveryAiPromptAndActivatesInOneStep() throws Exception {
        String challenge = challenge();
        String saved = mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(write(null, DOCUMENT, true)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID plan = version(saved);
        assertThat(JSON.readTree(saved).path("pending_prompt_item_ids").isEmpty()).isTrue();
        assertThat(JSON.readTree(saved).at("/active/plan_version_id").asText()).isEqualTo(plan.toString());
        assertThat(activeVersion(challenge)).isEqualTo(plan);
    }

    @Test
    void approvingOnSaveCoversTheSameContentAlreadySavedAsAPendingCandidate() throws Exception {
        String challenge = challenge();
        UUID plan = version(save(challenge, null, DOCUMENT));
        assertThat(activeVersion(challenge)).isNull();
        String again = mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(write(plan, DOCUMENT, true)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(version(again)).as("same content, same identity").isEqualTo(plan);
        assertThat(activeVersion(challenge)).isEqualTo(plan);
    }

    @Test
    void aSaveThatOmitsOrNullsApprovePromptsIsAcceptedAndLeavesThePromptsPending() throws Exception {
        String challenge = challenge();
        String omitted = "{\"expected_candidate_version_id\":null,\"document\":" + DOCUMENT + "}";
        String first = mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(omitted)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending_prompt_item_ids.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        UUID plan = version(first);
        String nulled = "{\"expected_candidate_version_id\":\"" + plan + "\",\"document\":" + DOCUMENT
                + ",\"approve_prompts\":null}";
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(nulled)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending_prompt_item_ids.length()").value(2));
        assertThat(activeVersion(challenge)).isNull();
    }

    @Test
    void savingWithoutApprovePromptsStillLeavesThePromptsPending() throws Exception {
        String challenge = challenge();
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(write(null, DOCUMENT, false))).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending_prompt_item_ids.length()").value(2));
        assertThat(activeVersion(challenge)).isNull();
    }

    @Test
    void aNewCandidateWithPendingPromptsNeverReplacesTheActiveVersionUntilApproved() throws Exception {
        String challenge = challenge();
        UUID first = version(save(challenge, null, deterministicOnly()));
        assertThat(activeVersion(challenge)).isEqualTo(first);

        String withAi = save(challenge, first, DOCUMENT);
        UUID second = version(withAi);
        assertThat(activeVersion(challenge)).as("the unapproved candidate must not run").isEqualTo(first);
        assertThat(JSON.readTree(withAi).at("/active/plan_version_id").asText()).isEqualTo(first.toString());
        assertThat(JSON.readTree(withAi).at("/candidate/plan_version_id").asText()).isEqualTo(second.toString());

        approve(challenge, second, "clarity");
        approve(challenge, second, "design");
        assertThat(activeVersion(challenge)).isEqualTo(second);

        UUID third = version(save(challenge, second, deterministicOnly().replace("\"weight\":100", "\"weight\":100.0")
                .replace("\"priority\":100", "\"priority\":90")));
        assertThat(activeVersion(challenge)).as("a runnable edit replaces the active version").isEqualTo(third);
    }

    @Test
    void approvingAVersionThatIsNotTheCandidateNeverActivatesIt() throws Exception {
        String challenge = challenge();
        UUID old = version(save(challenge, null, DOCUMENT));
        UUID candidate = version(save(challenge, old, DOCUMENT.replace("\"priority\":30", "\"priority\":200")
                .replace("Assess naming.", "Assess meaningful names.")));
        approve(challenge, old, "clarity");
        approve(challenge, old, "design");
        assertThat(activeVersion(challenge)).as("a superseded version is not the candidate").isNull();
        assertThat(candidate).isNotEqualTo(old);
    }

    @Test
    void approvingEveryPendingPromptInOneCallActivatesTheCandidateIdempotently() throws Exception {
        String challenge = challenge();
        UUID plan = version(save(challenge, null, DOCUMENT));
        assertThat(activeVersion(challenge)).isNull();
        String approval = route(challenge) + "/versions/" + plan + "/prompts/approval";

        mvc.perform(put(approval).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.pending_prompt_item_ids").isEmpty())
                .andExpect(jsonPath("$.active.plan_version_id").value(plan.toString()));
        assertThat(activeVersion(challenge)).isEqualTo(plan);

        mvc.perform(put(approval).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active.plan_version_id").value(plan.toString()));
        assertThat(activeVersion(challenge)).isEqualTo(plan);

        mvc.perform(put(approval)).andExpect(status().isUnauthorized());
        mvc.perform(put(approval).headers(user(STUDENT, "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(put(approval).headers(user(OTHER, "PROFESSOR"))).andExpect(status().isNotFound());
        mvc.perform(put(route(challenge) + "/versions/" + UUID.randomUUID() + "/prompts/approval")
                .headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isNotFound());
    }

    private void approve(String challenge, UUID plan, String itemId) throws Exception {
        String previews = mvc.perform(get(route(challenge) + "/versions/" + plan + "/prompts").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (var preview : JSON.readTree(previews)) {
            if (!itemId.equals(preview.path("item_id").asText())) {
                continue;
            }
            String request = JSON.writeValueAsString(java.util.Map.of("rubric_version_id",
                    preview.path("prompt").path("rubric_version_id").asText(),
                    "preview_sha256", preview.path("prompt").path("preview_sha256").asText()));
            mvc.perform(put(route(challenge) + "/versions/" + plan + "/items/" + itemId + "/prompt/approval")
                            .headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(request))
                    .andExpect(status().isOk());
        }
    }

    private UUID activeVersion(String challenge) {
        return jdbc.queryForList("select active_version_id from grading_plan_selections where challenge_id=?",
                UUID.class, challenge).getFirst();
    }

    private static String deterministicOnly() {
        var document = JSON.readTree(DOCUMENT).deepCopy();
        var deterministic = JSON.createArrayNode().add(document.path("items").get(0).deepCopy());
        ((tools.jackson.databind.node.ObjectNode) deterministic.get(0)).put("weight", 100);
        ((tools.jackson.databind.node.ObjectNode) document).set("items", deterministic);
        ((tools.jackson.databind.node.ObjectNode) document).set("instruction_sections", JSON.createArrayNode());
        return JSON.writeValueAsString(document);
    }

    private static String checksum(String content) throws java.security.NoSuchAlgorithmException {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private String attemptSave(String challenge, GradingPlanViews.WriteRequest request) {
        try {
            authoring.save(challenge, TEACHER, request);
            return "SAVED";
        } catch (ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException conflict) {
            return "CONFLICT";
        }
    }

    private String challenge() {
        var type = catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
        return challenges.saveAndFlush(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                .challengeType(type).userCreatorId(TEACHER).statement("Solve the exercise.")
                .organizationId(ORGANIZATION)
                .repositoryUrl("local://grading-plan-fixture").versionCommitSha("a".repeat(40))
                .creationDatetime(Instant.now()).version(1).build()).getId();
    }

    private String save(String challenge, UUID expected, String document) throws Exception {
        return mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(write(expected, document)))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse().getContentAsString();
    }

    private int count(String challenge) {
        return jdbc.queryForObject("select count(*) from grading_plan_versions where challenge_id=?", Integer.class, challenge);
    }

    private static String write(UUID expected, String document) {
        return write(expected, document, false);
    }

    private static String write(UUID expected, String document, boolean approvePrompts) {
        return "{\"expected_candidate_version_id\":" + (expected == null ? "null" : "\"" + expected + "\"")
                + ",\"document\":" + document + ",\"approve_prompts\":" + approvePrompts + "}";
    }

    private static UUID version(String response) {
        return UUID.fromString(JSON.readTree(response).at("/candidate/plan_version_id").asText());
    }

    private static String route(String challenge) {
        return "/api/practical-challenge/challenges/" + challenge + "/grading-plan";
    }

    private static HttpHeaders user(String identity, String role) {
        var headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, identity);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());
        return headers;
    }
}
