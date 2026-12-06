package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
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
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real security, HTTP serialization and durable authoring readback. */
@SpringBootTest(properties = {
        "springdoc.show-actuator=false",
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class EvaluationRubricIntegrationTest {
    private static final String BASE = "/api/practical-challenge";
    private static final String TEACHER = "10000000-0000-4000-8000-000000000010";
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Value("${app.api.public-path}")
    private String publicPath;

    @Test
    void swaggerPublishesTheActualSnakeCaseContractAndCompleteZeroWeightExample() throws Exception {
        String path = "$.paths['" + BASE + "/challenges/{challenge_id}/evaluation-rubric'].put";
        mvc.perform(get(publicPath + "/v3/api-docs").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath(path + ".requestBody.content['application/json']"
                    + ".examples['Correctness only, preserving evidence'].value.weights.correctness").value(100))
                .andExpect(jsonPath(path + ".requestBody.content['application/json']"
                    + ".examples['Correctness only, preserving evidence'].value.weights.style").value(0))
                .andExpect(jsonPath("$.components.schemas.EvaluationRubricResponse.properties.profile_version").exists())
                .andExpect(jsonPath("$.components.schemas.EvaluationRubricRequest.properties.preset_name").exists());
    }

    @Test
    void catalogContainsRealPresetsAndExcludesCustomProfiles() throws Exception {
        String challenge = create();
        select(challenge, custom(100, 0, 0, 0));
        mvc.perform(get(BASE + "/evaluation-profiles").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].preset_name").value("advanced"))
                .andExpect(jsonPath("$[0].weights.performance").value(25))
                .andExpect(jsonPath("$[1].preset_name").value("introductory"))
                .andExpect(jsonPath("$[1].weights.correctness").value(80))
                .andExpect(jsonPath("$[1].correctness_threshold").value(50));
    }

    @Test
    void savesReadsAndRetriesEquivalentCustomWithoutDuplicatingVersions() throws Exception {
        String challenge = create();
        String body = custom(100, 0, 0, 0);
        String first = select(challenge, body);
        String second = select(challenge, body);
        assertEquals(first, second);
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("custom"))
                .andExpect(jsonPath("$.preset_name").value("introductory"))
                .andExpect(jsonPath("$.preset_version").value(1))
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.weights.correctness").value(100))
                .andExpect(jsonPath("$.weights.performance").value(0))
                .andExpect(jsonPath("$.weights.complexity").value(0))
                .andExpect(jsonPath("$.weights.style").value(0))
                .andExpect(jsonPath("$.correctness_threshold").value(50))
                .andExpect(jsonPath("$.presetName").doesNotExist());
        assertEquals(1, countCustom(challenge));
        select(challenge, custom(70, 0, 20, 10));
        assertEquals(2, countCustom(challenge));
        assertEquals(80, jdbc.queryForObject("select w.weight from profile_dimension_weights w "
                + "join evaluation_profiles p on p.evaluation_profile_id=w.evaluation_profile_id "
                + "where p.name='introductory' and p.version=1 and w.dimension='CORRECTNESS'", Integer.class));
    }

    @Test
    void selectsBothExactPresetsAndRetriesWithoutCreatingProfiles() throws Exception {
        String challenge = create();
        for (String name : new String[]{"advanced", "introductory"}) {
            String body = "{\"mode\":\"preset\",\"preset_name\":\"" + name + "\",\"preset_version\":1}";
            assertEquals(select(challenge, body), select(challenge, body));
            mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.preset_name").value(name))
                    .andExpect(jsonPath("$.profile_version").value(1));
        }
        assertEquals(0, countCustom(challenge));
    }

    @Test
    void rejectsAmbiguousMissingUnknownFractionalAndOutOfRangeWeights() throws Exception {
        String challenge = create();
        String[] invalid = {custom(0, 0, 0, 0), custom(99, 0, 0, 0), custom(-1, 1, 0, 100),
                custom(101, 0, 0, -1), custom(100, 0, 0, 0).replace("100", "99.5"),
                custom(100, 0, 0, 0).replace(",\"style\":0", ""),
                custom(100, 0, 0, 0).replace("\"style\":0", "\"unknown\":0"),
                custom(100, 0, 0, 0).replace("\"custom\"", "\"preset\""),
                custom(100, 0, 0, 0).replace("\"preset_version\":1", "\"preset_version\":987"),
                custom(100, 0, 0, 0).replace("\"preset_version\":1", "\"preset_version\":1.5"),
                custom(100, 0, 0, 0).replace("introductory", "missing"),
                custom(100, 0, 0, 0).replace("\"mode\"", "\"profile_id\""),
                custom(100, 0, 0, 0).replace("\"weights\"", "\"params\""),
                custom(100, 0, 0, 0).replace("\"preset_name\"", "\"presetName\"")};
        for (String body : invalid) {
            mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        assertEquals(0, countCustom(challenge));
    }

    @Test
    void forbidsStudentWritesAndHidesOtherProfessorsChallenge() throws Exception {
        String challenge = create();
        mvc.perform(put(route(challenge)).headers(user("10000000-0000-4000-8000-000000000011", "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(custom(100, 0, 0, 0)))
                .andExpect(status().isForbidden());
        mvc.perform(put(route(challenge)).headers(user("10000000-0000-4000-8000-000000000012", "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(custom(100, 0, 0, 0)))
                .andExpect(status().isNotFound());
        mvc.perform(get(route(challenge)).headers(user("10000000-0000-4000-8000-000000000012", "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/evaluation-profiles")).andExpect(status().isUnauthorized());
    }

    @Test
    void customProfileCannotBeReusedByGuessingItsNameInAnotherChallenge() throws Exception {
        String first = create();
        String other = create();
        select(first, custom(100, 0, 0, 0));
        mvc.perform(put(route(other)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(custom(100, 0, 0, 0).replace("introductory", "challenge-" + first)))
                .andExpect(status().isBadRequest());
        assertEquals(0, countCustom(other));
    }

    @Test
    void styleChecksDefaultToAllAreSavedAndReadBack() throws Exception {
        String challenge = create();
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.style_checks.length()").value(3))
                .andExpect(jsonPath("$.style_checks[0]").value("NAMING"));
        String body = withStyleChecks(custom(40, 20, 20, 20), "[\"LONG_METHOD\"]");
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.style_checks.length()").value(1))
                .andExpect(jsonPath("$.style_checks[0]").value("LONG_METHOD"));
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.style_checks[0]").value("LONG_METHOD"));
        select(challenge, custom(40, 20, 20, 20));
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.style_checks.length()").value(3));
        assertEquals(2, countCustom(challenge));
    }

    @Test
    void invalidStyleChecksAreRejectedWithProblemDetails() throws Exception {
        String challenge = create();
        String[] invalid = {withStyleChecks(custom(40, 20, 20, 20), "[\"LINE_LENGTH\"]"),
                withStyleChecks(custom(40, 20, 20, 20), "[\"NAME_NOT_DESCRIPTIVE\"]"),
                withStyleChecks(custom(40, 20, 20, 20), "[]")};
        for (String body : invalid) {
            mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").exists());
        }
        assertEquals(0, countCustom(challenge));
    }

    @Test
    void emptyStyleChecksAreValidWhenTheStyleWeightIsZero() throws Exception {
        String challenge = create();
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(withStyleChecks(custom(70, 15, 15, 0), "[]"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.style_checks.length()").value(0));
    }

    @Test
    void theOptInStyleChecksAreSavedReadBackAndNotPartOfTheDefault() throws Exception {
        String challenge = create();
        String body = withStyleChecks(custom(40, 20, 20, 20),
                "[\"LARGE_CLASS\",\"NAMING\",\"SYSTEM_OUT_OUTSIDE_MAIN\",\"EMPTY_OR_BROAD_CATCH\",\"UNUSED_CODE\"]");
        mvc.perform(put(route(challenge)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.style_checks.length()").value(5))
                .andExpect(jsonPath("$.style_checks[0]").value("NAMING"))
                .andExpect(jsonPath("$.style_checks[4]").value("LARGE_CLASS"));
        mvc.perform(get(route(challenge)).headers(user(TEACHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.style_checks.length()").value(5));
        String other = create();
        mvc.perform(put(route(other)).headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(custom(40, 20, 20, 20)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.style_checks.length()").value(3));
    }

    private String withStyleChecks(String body, String checks) {
        return body.substring(0, body.length() - 1) + ",\"style_checks\":" + checks + "}";
    }

    private String create() throws Exception {
        String id = UUID.randomUUID().toString();
        String body = "{\"challenge_id\":\"" + id + "\",\"title\":\"Rubric exercise\","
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
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private String custom(int correctness, int performance, int complexity, int style) {
        return "{\"mode\":\"custom\",\"preset_name\":\"introductory\",\"preset_version\":1,\"weights\":{"
                + "\"correctness\":" + correctness + ",\"performance\":" + performance
                + ",\"complexity\":" + complexity + ",\"style\":" + style + "}}";
    }
}
