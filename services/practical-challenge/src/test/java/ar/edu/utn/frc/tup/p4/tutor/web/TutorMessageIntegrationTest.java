package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.FakeTutorMessageClient;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end verification of the tutor message endpoint with the real security
 * chain, persistence and in-process fake provider.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TutorMessageIntegrationTest {

    private static final String STUDENT_ID = "10000000-0000-4000-8000-000000000008";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private PracticalChallengeCatalog challengeCatalog;

    private AttemptFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new AttemptFixture(languageRepository, profileRepository,
                challengeTypeRepository, challengeRepository, attemptRepository);
        when(challengeCatalog.typeOf(any())).thenReturn(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
    }

    @Test
    void theAttemptOwnerReceivesTheFakeTutorResponse() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);

        mockMvc.perform(post(endpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"  How should I start?  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(FakeTutorMessageClient.FAKE_RESPONSE))
                .andExpect(jsonPath("$.state").value("completed"))
                .andExpect(jsonPath("$.conversation_id").isNotEmpty());

        AttemptEntity updated = attemptRepository.findById(attempt.getId()).orElseThrow();
        assertThat(updated.getLlmConversationId()).isNotBlank();
    }

    @Test
    void theAttemptOwnerReceivesTheFakeTutorResponseWithAcceptLanguage() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);

        mockMvc.perform(post(endpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT"))
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "es")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"  How should I start?  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(FakeTutorMessageClient.FAKE_RESPONSE))
                .andExpect(jsonPath("$.state").value("completed"))
                .andExpect(jsonPath("$.conversation_id").isNotEmpty());
    }

    @Test
    void anAttemptWithoutASessionOpensItOnTheFirstMessage() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);

        mockMvc.perform(post(endpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Question\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("completed"));
    }

    @Test
    void aDisabledAttemptIsRefusedBeforeTheProviderWithTheStableCode() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);
        jdbc.update("UPDATE attempts SET llm_allowed = false WHERE attempt_id = ?", attempt.getId());

        mockMvc.perform(post(endpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Question\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("TUTOR_DISABLED"))
                .andExpect(jsonPath("$.type").doesNotExist())
                .andExpect(jsonPath("$.message").value("The AI tutor is not enabled for this attempt"));

        AttemptEntity unchanged = attemptRepository.findById(attempt.getId()).orElseThrow();
        assertThat(unchanged.getLlmConversationId()).isNull();
    }

    @Test
    void aSubmittedAttemptCannotSendTutorMessages() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID, "session-1");
        attempt.recordSubmission("submitted-sha");
        attemptRepository.save(attempt);

        mockMvc.perform(post(endpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Question\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void anotherStudentCannotUseTheTutorSession() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID, "session-1");

        mockMvc.perform(post(endpoint(attempt))
                        .headers(user("10000000-0000-4000-8000-000000000004", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Question\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidInputIsRejectedBeforeTheApplicationService() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID, "session-1");

        mockMvc.perform(post(endpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingIdentityAndWrongRoleAreRejected() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID, "session-1");

        mockMvc.perform(post(endpoint(attempt))
                        .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Question\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(endpoint(attempt))
                        .headers(user(STUDENT_ID, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Question\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void getSessionReturnsExistingSessionForAttemptOwner() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID, "session-xyz");

        mockMvc.perform(get(sessionEndpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.session_id").value("session-xyz"));
    }

    @Test
    void getSessionWhenNotInitializedReturnsConflict() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);

        mockMvc.perform(get(sessionEndpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.message").value(
                        "The attempt " + attempt.getId() + " does not have an initialized tutor session"));
    }

    @Test
    void createSessionCannotInventAConversationBeforeTheFirstMessage() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);

        mockMvc.perform(post(sessionEndpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isConflict());
    }

    @Test
    void createSessionIsIdempotentWhenSessionAlreadyExists() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID, "existing-session");

        mockMvc.perform(post(sessionEndpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.session_id").value("existing-session"));
    }

    @Test
    void createSessionRejectsSubmittedAttempt() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID);
        attempt.recordSubmission("submitted-sha");
        attemptRepository.save(attempt);

        mockMvc.perform(post(sessionEndpoint(attempt))
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isConflict());
    }

    @Test
    void sessionEndpointsRejectAnotherStudent() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT_ID, "session-1");

        mockMvc.perform(get(sessionEndpoint(attempt))
                        .headers(user("10000000-0000-4000-8000-000000000004", "STUDENT")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(sessionEndpoint(attempt))
                        .headers(user("10000000-0000-4000-8000-000000000004", "STUDENT")))
                .andExpect(status().isForbidden());
    }

    private String endpoint(AttemptEntity attempt) {
        return "/api/practical-challenge/attempts/" + attempt.getId() + "/tutor/messages";
    }

    private String sessionEndpoint(AttemptEntity attempt) {
        return "/api/practical-challenge/attempts/" + attempt.getId() + "/tutor/session";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }
}
