package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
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
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The configurable criteria over real HTTP: catalog, presets, dry run, publication, versions and export. */
@SpringBootTest(properties = {
        "springdoc.show-actuator=false",
        "app.organization.multi-org-mode=off",
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.toolchain.javascript.enabled=true",
        "app.engine.local-node-runner.enabled=true",
        "app.toolchain.javascript.base-template-repository=https://git.test/org/base-template",
        "app.toolchain.javascript.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.toolchain.typescript.enabled=true",
        "app.toolchain.typescript.base-template-repository=https://git.test/org/base-template",
        "app.toolchain.typescript.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class CriteriaRubricIntegrationTest {

    private static final String BASE = "/api/practical-challenge";
    private static final String TEACHER = "10000000-0000-4000-8000-000000000010";
    private static final String OTHER_TEACHER = "10000000-0000-4000-8000-000000000011";
    private static final String YAML = "application/yaml";
    private static final String TEST_ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";

    private static final String DOCUMENT = """
            schema_version: 1
            language: JAVA
            base:
              preset_name: introductory
              preset_version: 1
              weights: {correctness: 60, performance: 0, complexity: 0, style: 0}
              style_checks: []
            criteria:
              block_weight: 40
              pending_policy: EXCLUDE
              items:
                - criterion_id: project_structure
                  importance: HIGH
                  params: {required_files: ["README.md"], forbidden_files: ["target/", "*.class"]}
            """;

    private static final String JAVASCRIPT_REFACTORING_DOCUMENT = """
            schema_version: 1
            language: JAVASCRIPT
            base:
              weights: {correctness: 70, performance: 0, complexity: 20, style: 10}
              style_checks: [UNUSED_CODE]
            """;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void refusesChallengeCreationWhenThePersonOmitsTheOrganizationHeader() throws Exception {
        String id = UUID.randomUUID().toString();
        String body = "{\"challenge_id\":\"" + id + "\",\"title\":\"Criteria exercise\","
                + "\"statement\":\"Print the answer\",\"difficulty\":\"BASIC\","
                + "\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\",\"language\":\"JAVA\",\"course_id\":\"course-1\"}";
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, TEACHER);
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");

        mvc.perform(post(BASE + "/challenges").headers(headers)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        assertEquals(0, jdbc.queryForObject(
                "select count(*) from practical_challenges where practical_challenge_id=?", Integer.class, id));
    }

    @Test
    void theCatalogListsTheCriteriaWithTypedParametersAndSupportPerLanguage() throws Exception {
        mvc.perform(get(BASE + "/criteria-catalog").param("language", "JAVA").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("JAVA"))
                .andExpect(jsonPath("$.categories[?(@.id=='project')].criteria[0].id").value("project_structure"))
                .andExpect(jsonPath("$.categories[?(@.id=='project')].criteria[0].params[0].id")
                        .value("required_files"))
                .andExpect(jsonPath("$.categories[?(@.id=='project')].criteria[0].params[0].type")
                        .value("TEXT_LIST"))
                .andExpect(jsonPath("$.categories[?(@.id=='functions')].criteria[0].id").value("short_functions"))
                .andExpect(jsonPath("$.categories[?(@.id=='functions')].criteria[0].params[0].id")
                        .value("max_statements"))
                .andExpect(jsonPath("$.categories[?(@.id=='functions')].criteria[0].params[0].default").value(25))
                .andExpect(jsonPath("$.categories[?(@.id=='functions')].criteria[0].params[0].default_value")
                        .doesNotExist())
                .andExpect(jsonPath("$.categories[?(@.id=='functions')].criteria[0].params[0].fallback")
                        .doesNotExist())
                .andExpect(jsonPath("$.categories[?(@.id=='functions')].criteria[0].applicability")
                        .value("APPLICABLE"))
                .andExpect(jsonPath("$.categories[?(@.id=='functions')].criteria[0].support.length()").value(4));
        mvc.perform(get(BASE + "/criteria-catalog").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.language").doesNotExist());
        mvc.perform(get(BASE + "/criteria-catalog").param("language", "COBOL").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyProfessorsCanUseTheCriteriaEndpoints() throws Exception {
        mvc.perform(get(BASE + "/criteria-catalog")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/criteria-catalog").headers(user("student", "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user("student", "STUDENT"))
                .contentType(YAML).content(DOCUMENT)).andExpect(status().isForbidden());
    }

    @Test
    void theLevelPresetsComeValidatedAndAdaptedToTheLanguage() throws Exception {
        mvc.perform(get(BASE + "/criteria-presets").param("language", "JAVA").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presets.length()").value(3))
                .andExpect(jsonPath("$.presets[0].id").value("introductory"))
                .andExpect(jsonPath("$.presets[2].id").value("advanced"))
                .andExpect(jsonPath("$.presets[0].rubric.valid").value(true))
                .andExpect(jsonPath("$.presets[0].rubric.rubric.criteria.block_weight").value(30))
                .andExpect(jsonPath("$.presets[0].rubric.effective_weights.dimensions.correctness").value(70.0));
    }

    @Test
    void theDryRunNormalizesAYamlWithoutSavingAnything() throws Exception {
        String challenge = create();

        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user(TEACHER, "PROFESSOR"))
                .contentType(YAML).content(DOCUMENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.rubric.base.correctness_threshold").value(50))
                .andExpect(jsonPath("$.rubric.criteria.items[0].importance").value("HIGH"))
                .andExpect(jsonPath("$.effective_weights.dimensions.custom_criteria").value(40.0))
                .andExpect(jsonPath("$.effective_weights.items[0].weight_in_block").value(100.0))
                .andExpect(jsonPath("$.effective_weights.items[0].weight_of_total").value(40.0));

        assertEquals(0, countCustom(challenge));
    }

    @Test
    void aCriterionThatOnlyAppliesToTypeScriptShowsNoReasonWhenTheDryRunMeasuresIt() throws Exception {
        String document = """
                schema_version: 1
                language: TYPESCRIPT
                base:
                  weights: {correctness: 60, performance: 0, complexity: 0, style: 0}
                  style_checks: []
                criteria:
                  block_weight: 40
                  pending_policy: EXCLUDE
                  items:
                    - criterion_id: clear_naming
                      importance: HIGH
                      params: {}
                """;

        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user(TEACHER, "PROFESSOR"))
                        .contentType(YAML).content(document))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.effective_weights.items[0].applicability").value("APPLICABLE"))
                .andExpect(jsonPath("$.effective_weights.items[0].weight_in_block").value(100.0))
                .andExpect(jsonPath("$.effective_weights.items[0].applicability_reason").doesNotExist());
    }

    @Test
    void theDryRunAndPublishUseTheLanguageOfAJavaScriptRefactoringChallenge() throws Exception {
        String challenge = create("REFACTORING", "JAVASCRIPT");

        mvc.perform(post(BASE + "/evaluation-rubric/validate")
                        .param("challenge_id", challenge)
                        .headers(user(TEACHER, "PROFESSOR"))
                        .contentType(YAML).content(JAVASCRIPT_REFACTORING_DOCUMENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.rubric.base.style_checks[0]").value("UNUSED_CODE"));

        publish(challenge, JAVASCRIPT_REFACTORING_DOCUMENT);

        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user(TEACHER, "PROFESSOR"))
                        .contentType(YAML).content(JAVASCRIPT_REFACTORING_DOCUMENT))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[?(@.code=='RUBRIC_STYLE_CHECK_NOT_APPLICABLE')]").exists());
    }

    @Test
    void theDryRunRejectsADocumentOfAnotherLanguage() throws Exception {
        String challenge = create("REFACTORING");

        mvc.perform(post(BASE + "/evaluation-rubric/validate")
                        .param("challenge_id", challenge)
                        .headers(user(TEACHER, "PROFESSOR"))
                        .contentType(YAML).content(JAVASCRIPT_REFACTORING_DOCUMENT))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[?(@.field=='language')]").exists());

        mvc.perform(put(route(challenge) + "/document").headers(user(TEACHER, "PROFESSOR"))
                        .contentType(YAML).content(JAVASCRIPT_REFACTORING_DOCUMENT))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theDryRunDoesNotRevealAChallengeTheCallerCannotSee() throws Exception {
        String challenge = create("REFACTORING", "JAVASCRIPT");

        mvc.perform(post(BASE + "/evaluation-rubric/validate")
                        .param("challenge_id", challenge)
                        .headers(user(OTHER_TEACHER, "PROFESSOR"))
                        .contentType(YAML).content(JAVASCRIPT_REFACTORING_DOCUMENT))
                .andExpect(status().isNotFound());

        mvc.perform(post(BASE + "/evaluation-rubric/validate")
                        .param("challenge_id", UUID.randomUUID().toString())
                        .headers(user(TEACHER, "PROFESSOR"))
                        .contentType(YAML).content(JAVASCRIPT_REFACTORING_DOCUMENT))
                .andExpect(status().isNotFound());
    }

    @Test
    void theDryRunAcceptsTheSameRubricAsJson() throws Exception {
        String json = "{\"schema_version\":1,\"language\":\"JAVA\",\"base\":{\"weights\":{\"correctness\":70,"
                + "\"performance\":0,\"complexity\":0,\"style\":0}},\"criteria\":{\"block_weight\":30,\"items\":["
                + "{\"criterion_id\":\"project_structure\",\"importance\":\"LOW\","
                + "\"params\":{\"required_files\":[\"README.md\"]}}]}}";

        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rubric.criteria.pending_policy").value("HOLD"))
                .andExpect(jsonPath("$.rubric.base.preset_name").value("introductory"));
    }

    @Test
    void anInvalidRubricIsAnswered422WithTheErrorOfEveryFieldAndItsPath() throws Exception {
        String bad = DOCUMENT.replace("block_weight: 40", "block_weight: 45")
                .replace("criterion_id: project_structure", "criterion_id: made_up");

        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user(TEACHER, "PROFESSOR"))
                .contentType(YAML).content(bad))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("PRACTICAL_EVALUATION_RUBRIC_DOCUMENT_INVALID"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field=='base.weights')].code").value("RUBRIC_WEIGHTS_TOTAL"))
                .andExpect(jsonPath("$.errors[?(@.field=='criteria.items[0].criterion_id')].code")
                        .value("RUBRIC_UNKNOWN_CRITERION"))
                .andExpect(jsonPath("$.errors[?(@.field=='criteria.items[0].criterion_id')].params.available[0]")
                        .value("short_functions"));
    }

    @Test
    void textThatIsNotARubricIsAnswered422InsteadOf500() throws Exception {
        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user(TEACHER, "PROFESSOR"))
                .contentType(YAML).content("a: [")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("RUBRIC_UNREADABLE"));
        mvc.perform(post(BASE + "/evaluation-rubric/validate").headers(user(TEACHER, "PROFESSOR"))
                .contentType(YAML).content("!!java.lang.Runtime {}")).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void publishingStoresAnImmutableVersionAndAnEquivalentRetryReusesIt() throws Exception {
        String challenge = create();

        String first = publish(challenge, DOCUMENT);
        String retry = publish(challenge, DOCUMENT);
        assertEquals(first, retry);
        assertEquals(1, countCustom(challenge));

        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("custom"))
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.weights.custom_criteria").value(40))
                .andExpect(jsonPath("$.weights.correctness").value(60))
                .andExpect(jsonPath("$.criteria.pending_policy").value("EXCLUDE"))
                .andExpect(jsonPath("$.criteria.items[0].criterion_id").value("project_structure"))
                .andExpect(jsonPath("$.criteria.items[0].name").value("Estructura del proyecto"))
                .andExpect(jsonPath("$.criteria.items[0].applicability").value("APPLICABLE"))
                .andExpect(jsonPath("$.criteria.items[0].effective_weight_of_total").value(40.0))
                .andExpect(jsonPath("$.effective_weights.custom_criteria").value(40.0));

        publish(challenge, DOCUMENT.replace("importance: HIGH", "importance: LOW"));
        assertEquals(2, countCustom(challenge));
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(jsonPath("$.profile_version").value(2))
                .andExpect(jsonPath("$.criteria.items[0].importance").value("LOW"));
        assertEquals(1, jdbc.queryForObject("select count(*) from profile_dimension_weights w join "
                + "evaluation_profiles p on p.evaluation_profile_id=w.evaluation_profile_id where "
                + "p.owner_challenge_id=? and p.version=1 and w.dimension='CUSTOM_CRITERIA'", Integer.class,
                challenge));
    }

    @Test
    void theExportedDocumentRoundTripsThroughYamlAndJson() throws Exception {
        String challenge = create();
        publish(challenge, DOCUMENT);

        String yaml = mvc.perform(get(route(challenge) + "/document").param("format", "yaml")
                        .headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(yaml.contains("criterion_id: project_structure"));
        assertTrue(yaml.contains("block_weight: 40"));
        MvcResult json = mvc.perform(get(route(challenge) + "/document").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.criteria.block_weight").value(40))
                .andExpect(jsonPath("$.base.preset_name").value("introductory")).andReturn();

        String again = publish(challenge, yaml);
        assertEquals(publish(challenge, DOCUMENT), again);
        assertEquals(1, countCustom(challenge));
        mvc.perform(put(route(challenge) + "/document").headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(json.getResponse().getContentAsString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profile_version").value(1));
    }

    @Test
    void aRubricWithoutCriteriaKeepsTheLegacyShape() throws Exception {
        String challenge = create();
        publish(challenge, DOCUMENT);

        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"custom\",\"preset_name\":\"introductory\",\"preset_version\":1,\"weights\":"
                        + "{\"correctness\":100,\"performance\":0,\"complexity\":0,\"style\":0}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criteria").doesNotExist())
                .andExpect(jsonPath("$.effective_weights").doesNotExist())
                .andExpect(jsonPath("$.weights.custom_criteria").doesNotExist());
        mvc.perform(get(BASE + "/evaluation-profiles").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(jsonPath("$[0].criteria").doesNotExist());
    }

    @Test
    void anotherProfessorCannotReadOrPublishAndAnUnknownPresetIsAnError() throws Exception {
        String challenge = create();

        mvc.perform(put(route(challenge) + "/document").headers(user(OTHER_TEACHER, "PROFESSOR"))
                .contentType(YAML).content(DOCUMENT)).andExpect(status().isNotFound());
        mvc.perform(get(route(challenge) + "/document").headers(user(OTHER_TEACHER, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(put(route(challenge) + "/document").headers(user(TEACHER, "PROFESSOR"))
                .contentType(YAML).content(DOCUMENT.replace("preset_name: introductory", "preset_name: missing")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].field").value("base.preset_name"));
        assertEquals(0, countCustom(challenge));
    }

    private String publish(String challenge, String body) throws Exception {
        String type = body.trim().startsWith("{") ? MediaType.APPLICATION_JSON_VALUE : YAML;
        return mvc.perform(put(route(challenge) + "/document").headers(user(TEACHER, "PROFESSOR"))
                .contentType(type).content(body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String create() throws Exception {
        return create("ALGORITHMS_WITH_AUTOMATIC_TESTS");
    }

    private String create(String type) throws Exception {
        return create(type, "JAVA");
    }

    private String create(String type, String language) throws Exception {
        String id = UUID.randomUUID().toString();
        String body = "{\"challenge_id\":\"" + id + "\",\"title\":\"Criteria exercise\","
                + "\"statement\":\"Print the answer\",\"difficulty\":\"BASIC\","
                + "\"type\":\"" + type + "\",\"language\":\"" + language + "\",\"course_id\":\"course-1\"}";
        mvc.perform(post(BASE + "/challenges").headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mvc, id);
        return id;
    }

    private int countCustom(String id) {
        return jdbc.queryForObject("select count(*) from evaluation_profiles where owner_challenge_id=?",
                Integer.class, id);
    }

    private String route(String id) {
        return BASE + "/challenges/" + id + "/evaluation-rubric";
    }

    private HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, TEST_ORGANIZATION_ID);
        return headers;
    }
}
