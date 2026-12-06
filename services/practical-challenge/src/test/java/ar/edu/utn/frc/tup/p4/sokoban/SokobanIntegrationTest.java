package ar.edu.utn.frc.tup.p4.sokoban;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.HttpCourseCohortAdapter;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real security, HTTP serialization and persistence of the whole Sokoban subsystem.
 *
 * <p>Layout used throughout (6x5): wall at (2,1), player at (1,1), gate at (1,2), box at (1,3), goal at (1,5).
 * Moving right from the start lands on the gate; once it is open, two more pushes put the box on the goal.
 */
@SpringBootTest(properties = {
        "springdoc.show-actuator=false",
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class SokobanIntegrationTest {

    private static final String BASE = "/api/practical-challenge/challenges/";
    private static final String TEACHER = "00000000-0000-4000-8000-000000000010";
    private static final String STUDENT = "00000000-0000-4000-8000-000000000011";
    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final String COHORT = "cohort-sokoban";

    private static final String LEVEL = """
            {"grid_width":6,"grid_height":5,"walls":[{"row":2,"col":1}],
             "player_start":{"row":1,"col":1},"box_start":{"row":1,"col":3},"goal":{"row":1,"col":5},
             "gates":[{"row":1,"col":2,"topic":"Collections (Map)","description":"Put a value in a Map",
                       "checks":[{"pattern":"Map<","missing_message":"Declare a Map"},
                                 {"pattern":"\\\\.put\\\\(","missing_message":"Call put"}]}]}
            """;

    private static final String SOLUTION = "Map<String,Integer> m = new HashMap<>(); m.put(\\\"a\\\", 1);";

    @MockitoBean
    private TeachingMembershipPort memberships;

    @MockitoBean
    private HttpCourseCohortAdapter courseCohorts;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private String create() throws Exception {
        String id = UUID.randomUUID().toString();
        String body = "{\"challenge_id\":\"" + id + "\",\"title\":\"Warehouse\",\"statement\":\"Push the box\","
                + "\"difficulty\":\"BASIC\",\"type\":\"SOKOBAN_CODE_GATES\",\"language\":\"JAVA\","
                + "\"course_id\":\"course-1\"}";
        mvc.perform(post("/api/practical-challenge/challenges").headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mvc, id);
        return id;
    }

    private String createInCohort(String cohortId) throws Exception {
        String id = UUID.randomUUID().toString();
        String body = "{\"challenge_id\":\"" + id + "\",\"title\":\"Warehouse\",\"statement\":\"Push the box\","
                + "\"difficulty\":\"BASIC\",\"type\":\"SOKOBAN_CODE_GATES\",\"language\":\"JAVA\","
                + "\"course_id\":\"course-1\",\"course_cohort_id\":\"" + cohortId + "\"}";
        mvc.perform(post("/api/practical-challenge/challenges").headers(user(TEACHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mvc, id);
        return id;
    }

    private String configured() throws Exception {
        String id = create();
        putLevel(id, LEVEL, TEACHER).andExpect(status().isOk());
        return id;
    }

    private String started() throws Exception {
        String id = configured();
        play(id, "/attempt/start", null).andExpect(status().isOk());
        return id;
    }

    private ResultActions putLevel(String id, String body, String professor) throws Exception {
        return mvc.perform(put(BASE + id + "/sokoban/level").headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions play(String id, String path, String body) throws Exception {
        var request = post(BASE + id + "/sokoban" + path).headers(user(STUDENT, "STUDENT"));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private ResultActions move(String id, String direction) throws Exception {
        return play(id, "/attempt/move", "{\"direction\":\"" + direction + "\"}");
    }

    private String gateId(String id) throws Exception {
        String json = mvc.perform(get(BASE + id + "/sokoban/level/public").headers(user(STUDENT, "STUDENT")))
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(json, "$.gates[0].id");
    }

    private ResultActions attempt(String id, String code, String direction) throws Exception {
        return play(id, "/attempt/gates/" + gateId(id) + "/attempt",
                "{\"code\":\"" + code + "\",\"direction\":\"" + direction + "\"}");
    }

    private static HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }

    @Test
    void creatorReadsTheCompleteLevelBackIncludingPatterns() throws Exception {
        String id = configured();

        mvc.perform(get(BASE + id + "/sokoban/level").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grid_width").value(6))
                .andExpect(jsonPath("$.walls.length()").value(1))
                .andExpect(jsonPath("$.gates[0].topic").value("Collections (Map)"))
                .andExpect(jsonPath("$.gates[0].checks.length()").value(2))
                .andExpect(jsonPath("$.gates[0].checks[1].missing_message").value("Call put"));
    }

    @Test
    void publicLevelNeverExposesChecksNorMissingMessages() throws Exception {
        String id = configured();

        mvc.perform(get(BASE + id + "/sokoban/level/public").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gates[0].description").value("Put a value in a Map"))
                .andExpect(jsonPath("$.gates[0].checks").doesNotExist())
                .andExpect(content().string(not(containsString("missing_message"))))
                .andExpect(content().string(not(containsString("Declare a Map"))))
                .andExpect(content().string(not(containsString("pattern"))));
    }

    @Test
    void invalidLevelsAreRejectedWithProblemDetailsNamingTheOffendingPart() throws Exception {
        String id = create();
        String outside = LEVEL.replace("\"goal\":{\"row\":1,\"col\":5}", "\"goal\":{\"row\":1,\"col\":9}");
        String twice = LEVEL.replace("\"gates\":[", "\"gates\":[{\"row\":1,\"col\":2,\"topic\":\"t\","
                + "\"description\":\"d\",\"checks\":[{\"pattern\":\"a\",\"missing_message\":\"m\"}]},");
        String regex = LEVEL.replace("Map<", "(unclosed");

        putLevel(id, outside, TEACHER).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERRORS + "invalid-sokoban-level"))
                .andExpect(jsonPath("$.detail").value(containsString("goal")));
        putLevel(id, twice, TEACHER).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERRORS + "invalid-sokoban-level"))
                .andExpect(jsonPath("$.detail").value(containsString("overlaps gates[0]")));
        putLevel(id, regex, TEACHER).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("regular expression")));
        putLevel(id, "{not json", TEACHER).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERRORS + "malformed-request-body"));
    }

    @Test
    void cohortRolesDecideWhoEditsTheLevelAndTheCreatorHasNoSpecialRole() throws Exception {
        String readOnly = "00000000-0000-4000-8000-000000000012";
        String coTeacher = "00000000-0000-4000-8000-000000000013";
        when(memberships.teachingMembershipOf(COHORT, TEACHER))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, TEACHER, TeachingRole.PROFESSOR)));
        String id = createInCohort(COHORT);
        when(memberships.teachingMembershipOf(COHORT, coTeacher))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, coTeacher, TeachingRole.PROFESSOR)));
        when(memberships.teachingMembershipOf(COHORT, readOnly))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, readOnly, TeachingRole.PROFESSOR_READ_ONLY)));

        putLevel(id, LEVEL, coTeacher).andExpect(status().isOk());
        mvc.perform(get(BASE + id + "/sokoban/level").headers(user(readOnly, "PROFESSOR")))
                .andExpect(status().isOk());
        putLevel(id, LEVEL, readOnly).andExpect(status().isForbidden());

        when(memberships.teachingMembershipOf(COHORT, TEACHER)).thenReturn(Optional.empty());
        putLevel(id, LEVEL, TEACHER).andExpect(status().isNotFound());
    }

    @Test
    void rolesAndOwnershipAreEnforced() throws Exception {
        String id = configured();

        putLevel(id, LEVEL, "00000000-0000-4000-8000-000000000012").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));
        mvc.perform(get(BASE + id + "/sokoban/level")
                        .headers(user("00000000-0000-4000-8000-000000000012", "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(put(BASE + id + "/sokoban/level").headers(user(STUDENT, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(LEVEL)).andExpect(status().isForbidden());
        mvc.perform(get(BASE + id + "/sokoban/level").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + id + "/sokoban/attempt/start").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + id + "/sokoban/level/public")).andExpect(status().isUnauthorized());
    }

    @Test
    void missingChallengeAndUnconfiguredLevelAreDistinctNotFounds() throws Exception {
        mvc.perform(get(BASE + "no-such-challenge/sokoban/level/public").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));
        String id = create();

        mvc.perform(get(BASE + id + "/sokoban/level/public").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "sokoban-level-not-configured"));
        mvc.perform(get(BASE + id + "/sokoban/level").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(jsonPath("$.type").value(ERRORS + "sokoban-level-not-configured"));
    }

    @Test
    void startIsIdempotentAndDoesNotResetProgress() throws Exception {
        String id = started();
        move(id, "up").andExpect(status().isOk()).andExpect(jsonPath("$.player.row").value(0));

        play(id, "/attempt/start", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.player.row").value(0))
                .andExpect(jsonPath("$.player_dir").value("up"));
        assertEquals(1, jdbc.queryForObject("select count(*) from sokoban_attempt_state where challenge_id=?",
                Integer.class, id));
    }

    @Test
    void movingBeforeStartingIsNotFound() throws Exception {
        String id = configured();

        move(id, "up").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "sokoban-attempt-not-started"));
    }

    @Test
    void wallsAndLockedGatesStopTheMoveWithoutAnError() throws Exception {
        String id = started();

        move(id, "down").andExpect(status().isOk()).andExpect(jsonPath("$.player.row").value(1))
                .andExpect(jsonPath("$.blocked_by_gate").doesNotExist());
        move(id, "right").andExpect(status().isOk()).andExpect(jsonPath("$.player.col").value(1))
                .andExpect(jsonPath("$.blocked_by_gate.topic").value("Collections (Map)"))
                .andExpect(jsonPath("$.blocked_by_gate.description").value("Put a value in a Map"));
    }

    @Test
    void anUnknownDirectionIsAnInvalidMove() throws Exception {
        String id = started();

        move(id, "diagonal").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERRORS + "invalid-move"));
    }

    @Test
    void aFailedAttemptReportsOnlyWhatIsMissingAndChangesNothing() throws Exception {
        String id = started();

        attempt(id, "Map<String,String> m;", "right").andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.failed_checks.length()").value(1))
                .andExpect(jsonPath("$.failed_checks[0]").value("Call put"))
                .andExpect(jsonPath("$.state").doesNotExist());
        mvc.perform(get(BASE + id + "/sokoban/attempt").headers(user(STUDENT, "STUDENT")))
                .andExpect(jsonPath("$.player.col").value(1))
                .andExpect(jsonPath("$.gates_resolved").value(0));
        String counts = jdbc.queryForObject("select gate_attempt_counts from sokoban_attempt_state "
                + "where challenge_id=?", String.class, id);
        assertEquals(true, counts.contains(":1"), counts);
    }

    @Test
    void aDirectionThatDoesNotReachTheGateIsAConflict() throws Exception {
        String id = started();

        attempt(id, SOLUTION, "up").andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERRORS + "gate-position-mismatch"));
        mvc.perform(get(BASE + id + "/sokoban/attempt").headers(user(STUDENT, "STUDENT")))
                .andExpect(jsonPath("$.gates_resolved").value(0));
    }

    @Test
    void anUnknownGateIsNotFound() throws Exception {
        String id = started();

        play(id, "/attempt/gates/" + UUID.randomUUID() + "/attempt", "{\"code\":\"x\",\"direction\":\"right\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "sokoban-gate-not-found"));
        play(id, "/attempt/gates/not-a-uuid/attempt", "{\"code\":\"x\",\"direction\":\"right\"}")
                .andExpect(status().isNotFound());
    }

    @Test
    void solvingTheGateOpensItAndTheBoxCanReachTheGoal() throws Exception {
        String id = started();

        attempt(id, SOLUTION, "right").andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(true))
                .andExpect(jsonPath("$.state.player.col").value(2))
                .andExpect(jsonPath("$.state.gates_resolved").value(1))
                .andExpect(jsonPath("$.state.score").value(70));
        move(id, "right").andExpect(jsonPath("$.box.col").value(4)).andExpect(jsonPath("$.solved").value(false));
        move(id, "right").andExpect(jsonPath("$.box.col").value(5)).andExpect(jsonPath("$.solved").value(true))
                .andExpect(jsonPath("$.completed_at").exists())
                .andExpect(jsonPath("$.score").value(100));
        move(id, "left").andExpect(jsonPath("$.player.col").value(4));
    }

    @Test
    void resetReturnsEverythingToTheInitialState() throws Exception {
        String id = started();
        attempt(id, SOLUTION, "right").andExpect(status().isOk());
        move(id, "right");
        move(id, "right");

        play(id, "/attempt/reset", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.player.row").value(1))
                .andExpect(jsonPath("$.player.col").value(1))
                .andExpect(jsonPath("$.box.col").value(3))
                .andExpect(jsonPath("$.solved").value(false))
                .andExpect(jsonPath("$.unlocked_gate_ids.length()").value(0))
                .andExpect(jsonPath("$.completed_at").doesNotExist())
                .andExpect(jsonPath("$.score").value(0));
        move(id, "right").andExpect(jsonPath("$.blocked_by_gate").exists());
    }

    @Test
    void replacingTheLevelDiscardsTheProgressOfTheStudents() throws Exception {
        String id = started();
        move(id, "up");

        putLevel(id, LEVEL, TEACHER).andExpect(status().isOk());

        mvc.perform(get(BASE + id + "/sokoban/attempt").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isNotFound());
        assertEquals(1, jdbc.queryForObject("select count(*) from sokoban_levels where challenge_id=?",
                Integer.class, id));
    }

    @Test
    void anOversizedSnippetIsRejected() throws Exception {
        String id = started();

        attempt(id, "a".repeat(10_001), "right").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERRORS + "invalid-gate-attempt"));
    }
}
