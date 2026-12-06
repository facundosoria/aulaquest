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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real security, HTTP serialization and persistence of the reusable professor evaluation profiles. */
@SpringBootTest(properties = {
        "springdoc.show-actuator=false",
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class EvaluationProfileLibraryIntegrationTest {
    private static final String BASE = "/api/practical-challenge";
    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";
    private static final String MINE = BASE + "/evaluation-profiles/mine";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired
    private ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository profiles;
    @org.springframework.beans.factory.annotation.Value("${app.api.public-path}")
    private String publicPath;

    @Test
    void aProfileSavedOnceIsSelectedOnTwoChallengesWithoutCreatingRows() throws Exception {
        String professor = professor();
        String name = "Library " + UUID.randomUUID();
        String profile = save(professor, name, 70, 0, 20, 10);
        String first = create(professor);
        String second = create(professor);
        int rows = count("select count(*) from evaluation_profiles");

        for (String challenge : new String[]{first, second}) {
            mvc.perform(put(route(challenge)).headers(user(professor, "PROFESSOR"))
                    .contentType(MediaType.APPLICATION_JSON).content(select(profile)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.evaluation_profile_id").value(profile))
                    .andExpect(jsonPath("$.mode").value("custom"))
                    .andExpect(jsonPath("$.library_name").value(name))
                    .andExpect(jsonPath("$.weights.correctness").value(70));
            mvc.perform(get(route(challenge)).headers(user(professor, "PROFESSOR")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.evaluation_profile_id").value(profile));
        }
        assertEquals(rows, count("select count(*) from evaluation_profiles"));
        assertEquals(2, count("select count(*) from practical_challenges where evaluation_profile_id = '" + profile + "'"));
    }

    @Test
    void listsOnlyMyProfilesAndNeverTheCatalogOrOtherProfessors() throws Exception {
        String mine = professor();
        String other = professor();
        String profile = save(mine, "Mine", 100, 0, 0, 0);
        save(other, "Theirs", 100, 0, 0, 0);
        mvc.perform(get(MINE).headers(user(mine, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].evaluation_profile_id").value(profile))
                .andExpect(jsonPath("$[0].library_name").value("Mine"))
                .andExpect(jsonPath("$[0].language").value("JAVA"));
        mvc.perform(get(BASE + "/evaluation-profiles").headers(user(mine, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].preset_name").value("advanced"))
                .andExpect(jsonPath("$[1].preset_name").value("introductory"));
        mvc.perform(get(MINE).headers(user(professor(), "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void anotherProfessorCannotSelectOrRetireMyProfile() throws Exception {
        String mine = professor();
        String other = professor();
        String profile = save(mine, "Private", 100, 0, 0, 0);
        String theirChallenge = create(other);
        String unknown = UUID.randomUUID().toString();

        String foreign = mvc.perform(put(route(theirChallenge)).headers(user(other, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(select(profile)))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        String missing = mvc.perform(put(route(theirChallenge)).headers(user(other, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(select(unknown)))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertEquals(JSON.readTree(foreign).get("detail"), JSON.readTree(missing).get("detail"));
        mvc.perform(delete(MINE + "/" + profile).headers(user(other, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(delete(MINE + "/" + unknown).headers(user(other, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get(MINE).headers(user(mine, "PROFESSOR"))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void retiringHidesAndBlocksTheProfileButNeverBreaksAChallengeThatSelectsIt() throws Exception {
        String professor = professor();
        String profile = save(professor, "Retire me", 100, 0, 0, 0);
        String challenge = create(professor);
        mvc.perform(put(route(challenge)).headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(select(profile))).andExpect(status().isOk());

        mvc.perform(delete(MINE + "/" + profile).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict());

        mvc.perform(put(route(challenge)).headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"preset\",\"preset_name\":\"introductory\",\"preset_version\":1}"))
                .andExpect(status().isOk());
        mvc.perform(delete(MINE + "/" + profile).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNoContent());

        mvc.perform(get(MINE).headers(user(professor, "PROFESSOR"))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put(route(challenge)).headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(select(profile))).andExpect(status().isBadRequest());
        mvc.perform(delete(MINE + "/" + profile).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNotFound());
        assertEquals(1, count("select count(*) from evaluation_profiles where evaluation_profile_id = '"
                + profile + "' and is_active = false"));
        assertEquals(4, count("select count(*) from profile_dimension_weights where evaluation_profile_id = '"
                + profile + "'"));
        save(professor, "Retire me", 100, 0, 0, 0);
    }

    @Test
    void validatesNamesWeightsAndDuplicatesLikeTheCustomRubric() throws Exception {
        String professor = professor();
        save(professor, "Unique", 100, 0, 0, 0);
        String[] invalid = {body("Unique", 100, 0, 0, 0), body("unique", 100, 0, 0, 0), body("", 100, 0, 0, 0),
                body("x".repeat(101), 100, 0, 0, 0), body("Bad", 99, 0, 0, 0),
                body("Bad", 100, 0, 0, 0).replace("introductory", "missing"),
                body("Bad", 100, 0, 0, 0).replace("\"name\"", "\"nome\""),
                withStyleChecks(body("Bad", 100, 0, 0, 0), "[\"LINE_LENGTH\"]")};
        for (String json : invalid) {
            mvc.perform(post(MINE).headers(user(professor, "PROFESSOR"))
                    .contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(MINE).headers(user(professor, "PROFESSOR"))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void twoProfessorsMayUseTheSameName() throws Exception {
        String first = professor();
        String second = professor();
        String firstProfile = save(first, "Common", 100, 0, 0, 0);
        String secondProfile = save(second, "COMMON", 100, 0, 0, 0);
        assertNotEquals(firstProfile, secondProfile);
        mvc.perform(get(MINE).headers(user(first, "PROFESSOR"))).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].evaluation_profile_id").value(firstProfile));
        mvc.perform(get(MINE).headers(user(second, "PROFESSOR"))).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].evaluation_profile_id").value(secondProfile));
        assertEquals(first, jdbc.queryForObject("select owner_professor_id from evaluation_profiles "
                + "where evaluation_profile_id = ?", String.class, UUID.fromString(firstProfile)));
        assertEquals(second, jdbc.queryForObject("select owner_professor_id from evaluation_profiles "
                + "where evaluation_profile_id = ?", String.class, UUID.fromString(secondProfile)));
    }

    @Test
    void anotherProfessorNeverSeesTheNameOrIdOfMyProfileOnAnySurface() throws Exception {
        String owner = professor();
        String intruder = professor();
        String secret = "Secret-" + UUID.randomUUID();
        String profile = save(owner, secret, 100, 0, 0, 0);
        String mine = create(owner);
        mvc.perform(put(route(mine)).headers(user(owner, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(select(profile))).andExpect(status().isOk());
        String theirs = create(intruder);

        String denied = mvc.perform(put(route(theirs)).headers(user(intruder, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(select(profile)))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        String unknown = mvc.perform(put(route(theirs)).headers(user(intruder, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(select(UUID.randomUUID().toString())))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertEquals(JSON.readTree(unknown).get("detail"), JSON.readTree(denied).get("detail"));
        assertEquals(JSON.readTree(unknown).get("type"), JSON.readTree(denied).get("type"));

        for (String path : new String[]{route(theirs), route(theirs) + "/document", BASE + "/evaluation-profiles",
                MINE, route(mine), route(mine) + "/document"}) {
            String body = mvc.perform(get(path).headers(user(intruder, "PROFESSOR")))
                    .andReturn().getResponse().getContentAsString();
            assertFalse(body.contains(secret), path);
            assertFalse(body.contains(profile), path);
        }
        mvc.perform(get(route(theirs)).headers(user(intruder, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.library_name").doesNotExist());
    }

    @Test
    void retiringWaitsForAConcurrentSelectionAndThenAnswersConflict() throws Exception {
        String professor = professor();
        String profile = save(professor, "Race", 100, 0, 0, 0);
        String challenge = create(professor);
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        var retire = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CompletableFuture<Integer>>();
        tx.executeWithoutResult(status -> {
            // The selecting transaction holds the profile lock and has already pointed the challenge at it.
            profiles.lockByIdAndOwnerProfessorId(UUID.fromString(profile), professor).orElseThrow();
            jdbc.update("update practical_challenges set evaluation_profile_id = ? where practical_challenge_id = ?",
                    UUID.fromString(profile), challenge);
            retire.set(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return mvc.perform(delete(MINE + "/" + profile).headers(user(professor, "PROFESSOR")))
                            .andReturn().getResponse().getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }));
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            assertFalse(retire.get().isDone(), "retire must wait for the selecting transaction");
        });
        assertEquals(409, retire.get().get(10, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(1, count("select count(*) from evaluation_profiles where evaluation_profile_id = '"
                + profile + "' and is_active = true"));
    }

    @Test
    void libraryModeIsStrictAndStudentsAreForbidden() throws Exception {
        String professor = professor();
        String profile = save(professor, "Strict", 100, 0, 0, 0);
        String challenge = create(professor);
        String[] invalid = {"{\"mode\":\"library\"}",
                "{\"mode\":\"library\",\"library_profile_id\":\"not-a-uuid\"}",
                "{\"mode\":\"library\",\"library_profile_id\":\"" + profile + "\",\"preset_name\":\"introductory\"}",
                "{\"mode\":\"preset\",\"preset_name\":\"introductory\",\"preset_version\":1,"
                        + "\"library_profile_id\":\"" + profile + "\"}"};
        for (String json : invalid) {
            mvc.perform(put(route(challenge)).headers(user(professor, "PROFESSOR"))
                    .contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(MINE).headers(user("student", "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(post(MINE).headers(user("student", "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content(body("Nope", 100, 0, 0, 0))).andExpect(status().isForbidden());
        mvc.perform(delete(MINE + "/" + profile).headers(user("student", "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
    }

    @Test
    void swaggerPublishesTheLibraryContractInSnakeCase() throws Exception {
        String schemas = "$.components.schemas.";
        mvc.perform(get(publicPath + "/v3/api-docs").headers(user(professor(), "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['" + MINE + "'].get").exists())
                .andExpect(jsonPath("$.paths['" + MINE + "'].post").exists())
                .andExpect(jsonPath("$.paths['" + MINE + "/{evaluation_profile_id}'].delete").exists())
                .andExpect(jsonPath(schemas + "EvaluationProfileLibraryRequest.properties.preset_name").exists())
                .andExpect(jsonPath(schemas + "EvaluationRubricRequest.properties.library_profile_id").exists())
                .andExpect(jsonPath(schemas + "EvaluationRubricResponse.properties.library_name").exists());
    }

    private String save(String professor, String name, int correctness, int performance, int complexity, int style)
            throws Exception {
        String response = mvc.perform(post(MINE).headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body(name, correctness, performance, complexity, style)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.library_name").value(name))
                .andExpect(jsonPath("$.mode").value("custom"))
                .andExpect(jsonPath("$.preset_name").value("introductory"))
                .andReturn().getResponse().getContentAsString();
        JsonNode node = JSON.readTree(response);
        assertEquals(1, node.get("profile_version").asInt());
        return node.get("evaluation_profile_id").asText();
    }

    private String create(String professor) throws Exception {
        String id = UUID.randomUUID().toString();
        String json = "{\"challenge_id\":\"" + id + "\",\"title\":\"Library exercise\","
                + "\"statement\":\"Print the answer\",\"difficulty\":\"BASIC\","
                + "\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\",\"language\":\"JAVA\",\"course_id\":\"course-1\"}";
        mvc.perform(post(BASE + "/challenges").headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mvc, id);
        return id;
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private static String professor() {
        return UUID.randomUUID().toString();
    }

    private static String select(String profile) {
        return "{\"mode\":\"library\",\"library_profile_id\":\"" + profile + "\"}";
    }

    private static String body(String name, int correctness, int performance, int complexity, int style) {
        return "{\"name\":\"" + name + "\",\"preset_name\":\"introductory\",\"preset_version\":1,\"weights\":{"
                + "\"correctness\":" + correctness + ",\"performance\":" + performance
                + ",\"complexity\":" + complexity + ",\"style\":" + style + "}}";
    }

    private static String withStyleChecks(String json, String checks) {
        return json.substring(0, json.length() - 1) + ",\"style_checks\":" + checks + "}";
    }

    private static String route(String id) {
        return BASE + "/challenges/" + id + "/evaluation-rubric";
    }

    private static HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }
}
