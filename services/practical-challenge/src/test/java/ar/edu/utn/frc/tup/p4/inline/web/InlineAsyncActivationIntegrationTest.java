package ar.edu.utn.frc.tup.p4.inline.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Local check of the asynchronous opening of an inline attempt through the real HTTP stack: the
 * Motor asked for activation, so the attempt stays closed (409 ACTIVATION_PENDING) until the Motor
 * activates it without a desktop, then it opens with the academic deadline and refuses late answers.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "spring.datasource.url=jdbc:h2:mem:inline-async-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class InlineAsyncActivationIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final String ATTEMPTS = "/api/practical-challenge/attempts/";
    private static final String ORGANIZATION = "7e570000-0000-4000-8000-000000000001";
    private static final String STUDENT = "10000000-0000-4000-8000-0000000000a1";
    private static final String KEY = "{\"type\":\"BUG_HUNTING\",\"scoring_mode\":null,\"source\":null,"
            + "\"bugs\":[{\"id\":\"b1\",\"lines\":{\"from\":2,\"to\":2},\"description\":null}],"
            + "\"blanks\":[],\"sql\":null}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MutableClock clock;

    private AttemptEntity attempt;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    @BeforeEach
    void opensAnInlineAttemptAsTheMotorAsynchronousOpeningLeavesIt() {
        clock.set(START);
        attempt = new AttemptFixture(context).createAttemptOfType(STUDENT, "-bug-hunting-v1");
        String challengeId = attempt.getPracticalChallenge().getId();
        UUID version = UUID.randomUUID();
        jdbc.update("insert into inline_grading_versions (inline_grading_version_id, practical_challenge_id, "
                + "template_commit_sha, source, answer_key, created_at) values (?, ?, ?, ?, ?, ?)",
                version, challengeId, "a".repeat(40), "int a = 1;\nint b = a - 1;\nreturn b;\n", KEY,
                Timestamp.from(START));
        // What startInline stores when the Motor sends activation_required=true and an absolute deadline.
        jdbc.update("update attempts set inline_grading_version_id = ?, answer_source = 'INLINE', "
                + "repository_url = null, provisioning_status = 'READY', provisioning_updated_at = null, "
                + "deadline = null, "
                + "activation_required = true, absolute_deadline = ? where attempt_id = ?",
                version, Timestamp.from(START.plus(7, ChronoUnit.DAYS)), attempt.getId());
    }

    private HttpHeaders student() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, STUDENT);
        headers.add(IdentityHeaders.USER_ROLES, "STUDENT");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        return headers;
    }

    private HttpHeaders motor() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ping.read");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        return headers;
    }

    private String answer(int revision) {
        return "{\"revision\":" + revision + ",\"answer\":{\"bug_ranges\":[{\"from\":2,\"to\":2}],\"blanks\":{}}}";
    }

    @Test
    void staysClosedUntilTheMotorActivatesItThenOpensWithItsDeadline() throws Exception {
        Instant deadline = START.plus(90, ChronoUnit.MINUTES);

        // 1. The Motor reads the status: activation required, no desktop, READY, data plane closed.
        mockMvc.perform(get(ATTEMPTS + attempt.getId() + "/provisioning-status").headers(motor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.activation_required").value(true))
                .andExpect(jsonPath("$.activation_state").value("PENDING"))
                .andExpect(jsonPath("$.desktop_required").value(false))
                .andExpect(jsonPath("$.data_plane_allowed").value(false))
                .andExpect(jsonPath("$.absolute_deadline_at").isNotEmpty());

        // 2. The student cannot read nor answer it yet.
        mockMvc.perform(get(ATTEMPTS + attempt.getId() + "/inline").headers(student()))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "3"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_ACTIVATION_PENDING"));
        mockMvc.perform(put(ATTEMPTS + attempt.getId() + "/answer").headers(student())
                        .contentType(MediaType.APPLICATION_JSON).content(answer(0)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ACTIVATION_PENDING"));

        // 3. The Motor activates it without a desktop session, with the academic deadline.
        String activation = "{\"attempt_id\":\"" + attempt.getId() + "\",\"student_id\":\"" + STUDENT
                + "\",\"course_id\":null,\"started_at\":\"" + START + "\",\"deadline\":\"" + deadline
                + "\",\"activation_key\":\"" + UUID.randomUUID() + "\",\"desktop_session_id\":null}";
        mockMvc.perform(post(ATTEMPTS + attempt.getId() + "/activation").headers(motor())
                        .contentType(MediaType.APPLICATION_JSON).content(activation))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVATED"))
                .andExpect(jsonPath("$.data_plane_allowed").value(true))
                .andExpect(jsonPath("$.deadline").value(deadline.toString()));

        // 4. The student reads it with its deadline and answers it.
        mockMvc.perform(get(ATTEMPTS + attempt.getId() + "/inline").headers(student()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_type").value("BUG_HUNTING"))
                .andExpect(jsonPath("$.deadline").value(deadline.toString()));
        mockMvc.perform(put(ATTEMPTS + attempt.getId() + "/answer").headers(student())
                        .contentType(MediaType.APPLICATION_JSON).content(answer(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1));

        // 5. Once the recorded deadline passed, Practical refuses the late answer on its own. The inline
        // check reads the wall clock, so the deadline the activation recorded is moved to the past.
        jdbc.update("update attempts set deadline = ? where attempt_id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), attempt.getId());
        mockMvc.perform(put(ATTEMPTS + attempt.getId() + "/answer").headers(student())
                        .contentType(MediaType.APPLICATION_JSON).content(answer(1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_INLINE_DEADLINE_PASSED"));
    }
}
