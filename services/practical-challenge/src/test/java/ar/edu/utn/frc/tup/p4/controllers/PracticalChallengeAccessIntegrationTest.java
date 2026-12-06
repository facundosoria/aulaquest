package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the challenge access rules: gateway headers, real
 * security chain, real service and real persistence. Every test creates its
 * own data with unique ids.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class PracticalChallengeAccessIntegrationTest {

    private static final String BASE_PATH = "/api/practical-challenge/challenges";

    private static final String VERSION_COMMIT_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    private static final String COURSE_ID = "course-1";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void onlyAProfessorCanCreateAndTheStoredCreatorIsTheHeaderId() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();

        mockMvc.perform(create(challenge, user(professor, "PROFESSOR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.provisioning_status").value("PROVISIONING"));
        ProvisionedChallenges.awaitReady(mockMvc, challenge);
        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository_url").value("local://" + repositorySlugOf(challenge)))
                .andExpect(jsonPath("$.version_commit_sha").value(VERSION_COMMIT_SHA));
        mockMvc.perform(create(UUID.randomUUID().toString(), user("10000000-0000-4000-8000-000000000001", "STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(create(UUID.randomUUID().toString(), service("MS")))
                .andExpect(status().isForbidden());
        mockMvc.perform(create(UUID.randomUUID().toString(), new HttpHeaders()))
                .andExpect(status().isUnauthorized());

        assertEquals(professor, storedCreatorOf(challenge));
        assertEquals(COURSE_ID, storedCourseOf(challenge));
    }

    @Test
    void aProfessorListsOnlyTheirOwnChallenges() throws Exception {
        String professorA = UUID.randomUUID().toString();
        String professorB = UUID.randomUUID().toString();
        String challengeA = createChallengeAs(professorA);
        createChallengeAs(professorB);

        mockMvc.perform(get(BASE_PATH).headers(user(professorA, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(challengeA));
    }

    @Test
    void reusesTheExistingCatalogWhenCreatingASecondChallengeOfTheSameType() throws Exception {
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();

        mockMvc.perform(create(first, user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("ALGORITHMS_WITH_AUTOMATIC_TESTS"))
                .andExpect(jsonPath("$.language").value("JAVA"));
        // The second creation reuses the existing challenge type, profile and
        // language. Before the fix the response was built from the detached lazy
        // catalog and failed with LazyInitializationException (500).
        mockMvc.perform(create(second, user("20000000-0000-4000-8000-000000000002", "PROFESSOR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("ALGORITHMS_WITH_AUTOMATIC_TESTS"))
                .andExpect(jsonPath("$.language").value("JAVA"))
                .andExpect(jsonPath("$.title").value("Add two numbers"));
        ProvisionedChallenges.awaitReady(mockMvc, second);
        mockMvc.perform(get(BASE_PATH + "/" + second).headers(user("20000000-0000-4000-8000-000000000002", "PROFESSOR")))
                .andExpect(jsonPath("$.repository_url").value("local://" + repositorySlugOf(second)))
                .andExpect(jsonPath("$.version_commit_sha").value(VERSION_COMMIT_SHA));
    }

    @Test
    void studentsAndServicesCannotListChallenges() throws Exception {
        mockMvc.perform(get(BASE_PATH).headers(user("10000000-0000-4000-8000-000000000001", "STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE_PATH).headers(service("MS")))
                .andExpect(status().isForbidden());
    }

    @Test
    void theCreatorSeesTheFullDetailAlsoWithTheStudentRoleToo() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createChallengeAs(professor);

        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository_url").value("local://" + repositorySlugOf(challenge)))
                .andExpect(jsonPath("$.version_commit_sha").value(VERSION_COMMIT_SHA));
        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(user(professor, "PROFESSOR,STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository_url").value("local://" + repositorySlugOf(challenge)));
    }

    @Test
    void aStudentSeesTheChallengeWithoutTheContentReference() throws Exception {
        String challenge = createChallengeAs(UUID.randomUUID().toString());

        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(user("10000000-0000-4000-8000-000000000001", "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Add two numbers"))
                .andExpect(jsonPath("$.statement").value("Read two numbers and print their sum."))
                .andExpect(jsonPath("$.repository_url").value(nullValue()))
                .andExpect(jsonPath("$.version_commit_sha").value(nullValue()));
    }

    @Test
    void aCallerWithBothRolesWhoDoesNotOwnTheChallengeGetsTheStudentView() throws Exception {
        String challenge = createChallengeAs(UUID.randomUUID().toString());

        mockMvc.perform(get(BASE_PATH + "/" + challenge)
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR,STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository_url").value(nullValue()));
    }

    @Test
    void anotherProfessorAndAnUnknownIdGetTheSameNotFound() throws Exception {
        String challenge = createChallengeAs(UUID.randomUUID().toString());
        HttpHeaders otherProfessor = user(UUID.randomUUID().toString(), "PROFESSOR");

        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(otherProfessor))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(BASE_PATH + "/" + UUID.randomUUID()).headers(otherProfessor))
                .andExpect(status().isNotFound());
    }

    @Test
    void aChallengeWithoutOwnerIsHiddenFromProfessors() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createChallengeAs(professor);
        jdbcTemplate.update(
                "update practical_challenges set user_creator_id = null where practical_challenge_id = ?",
                challenge);

        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(user("10000000-0000-4000-8000-000000000001", "STUDENT")))
                .andExpect(status().isOk());
    }

    @Test
    void servicesAndAnonymousCallersCannotReadTheDetail() throws Exception {
        String challenge = createChallengeAs(UUID.randomUUID().toString());

        mockMvc.perform(get(BASE_PATH + "/" + challenge).headers(service("MS")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE_PATH + "/" + challenge))
                .andExpect(status().isUnauthorized());
    }

    private MockHttpServletRequestBuilder create(String challengeId, HttpHeaders headers) throws Exception {
        return post(BASE_PATH)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request(challengeId)));
    }

    private String createChallengeAs(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(create(challengeId, user(professorId, "PROFESSOR")))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    private String storedCreatorOf(String challengeId) {
        return jdbcTemplate.queryForObject(
                "select user_creator_id from practical_challenges where practical_challenge_id = ?",
                String.class, challengeId);
    }

    private String storedCourseOf(String challengeId) {
        return jdbcTemplate.queryForObject(
                "select course_id from practical_challenges where practical_challenge_id = ?",
                String.class, challengeId);
    }

    private String repositorySlugOf(String challengeId) {
        return jdbcTemplate.queryForObject(
                "select repository_slug from practical_challenges where practical_challenge_id = ?",
                String.class, challengeId);
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "engine-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        return headers;
    }

    private PracticalChallengeRequest request(String challengeId) {
        return new PracticalChallengeRequest(
                challengeId,
                "Add two numbers",
                "Read two numbers and print their sum.",
                Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA,
                COURSE_ID
        );
    }
}
