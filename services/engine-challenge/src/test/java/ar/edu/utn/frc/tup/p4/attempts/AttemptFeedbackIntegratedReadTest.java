package ar.edu.utn.frc.tup.p4.attempts;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** Exercises feedback HTTP reads with persisted academic facts and a fake Tema 05 transport. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
@AutoConfigureMockMvc
@Import(AttemptFeedbackIntegratedReadTest.FeedbackTransportConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptFeedbackIntegratedReadTest {
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final String CORRECTION_ID = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";
    private static final String OTHER_CORRECTION_ID = "22222222-2222-4222-8222-222222222222";
    private static final String SCOPE = "practical-challenge.ping.read";
    private static final String SERVICE_ID = "practical";
    private static final String BASE = "http://gateway.test/attempts/" + ATTEMPT_ID;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AttemptRepository attempts;
    @Autowired
    private AttemptResultRepository results;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private FeedbackTransport transport;
    @Value("${app.api.private-path}")
    private String privatePath;
    @MockitoBean
    private GatewayServiceTokenProvider tokens;
    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    @ParameterizedTest
    @ValueSource(strings = {"CANONICAL_EXAM", "NODE_EXAM", "AFTER_CLOSE"})
    void embargoHidesIndividualResultsAndPracticalFeedback(String policy) throws Exception {
        saveCompletedAttempt();
        AttemptEntity attempt = attempts.findById(ATTEMPT_ID).orElseThrow();
        attempt.setExam("CANONICAL_EXAM".equals(policy));
        attempt.setNodeExamMode("NODE_EXAM".equals(policy));
        attempt.setExpiresAt(LocalDateTime.now().plusDays(1));
        attempts.saveAndFlush(attempt);
        if ("AFTER_CLOSE".equals(policy)) {
            ChallengeVersionEntity version = versions.findById(VERSION_ID).orElseThrow();
            version.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);
            version.setDueDate(LocalDateTime.now().plusDays(1));
            versions.saveAndFlush(version);
        }
        for (String read : new String[] {"summary", "review"}) {
            mockMvc.perform(studentRequest(read)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.feedback_state").value("WITHHELD_BY_POLICY"))
                    .andExpect(jsonPath("$.correction_id").isEmpty())
                    .andExpect(jsonPath("$.result.score").isEmpty());
        }
        transport.server().verify();
    }

    @Test
    void storedCorrectionDrivesSummaryAndReviewWithTheAcademicCountedScore() throws Exception {
        saveCompletedAttempt();
        when(tokens.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("service-token");

        transport.server().expect(requestTo(BASE + "/correction/summary"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, "es-AR"))
                .andRespond(withSuccess("{\"correction_id\":\"" + OTHER_CORRECTION_ID
                        + "\",\"summary_items\":[{\"message\":\"wrong correction\"}]}", MediaType.APPLICATION_JSON));
        transport.server().expect(requestTo(BASE + "/corrections/" + CORRECTION_ID))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, "es-AR"))
                .andRespond(withSuccess(correction(), MediaType.APPLICATION_JSON));
        transport.server().expect(requestTo(BASE + "/corrections/" + CORRECTION_ID))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess(correction(), MediaType.APPLICATION_JSON));

        mockMvc.perform(studentRequest("summary").header(HttpHeaders.ACCEPT_LANGUAGE, "es-AR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.correction_id").value(CORRECTION_ID))
                .andExpect(jsonPath("$.feedback_state").value("AVAILABLE"))
                .andExpect(jsonPath("$.result.score").value(85.0))
                .andExpect(jsonPath("$.result.counted_score").value(85.0))
                .andExpect(jsonPath("$.summary_items[0].message").value("stored correction"));

        mockMvc.perform(studentRequest("review"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correction_id").value(CORRECTION_ID))
                .andExpect(jsonPath("$.result.counted_score").value(85.0))
                .andExpect(jsonPath("$.correction.technical_quality").value(90))
                .andExpect(jsonPath("$.correction.feedback_items[0].message").value("stored correction"));

        for (String read : new String[] {"summary", "review"}) {
            mockMvc.perform(get(privatePath + "/attempts/" + ATTEMPT_ID + "/" + read)
                            .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                            .header(IdentityHeaders.USER_ROLES, "STUDENT")
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                    .andExpect(status().isForbidden());
        }
        transport.server().verify();
    }

    private MockHttpServletRequestBuilder studentRequest(String read) {
        return get(privatePath + "/attempts/" + ATTEMPT_ID + "/" + read)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private void saveCompletedAttempt() {
        transport.server().reset();
        results.findByAttemptId(ATTEMPT_ID).ifPresent(results::delete);
        attempts.deleteById(ATTEMPT_ID);
        versions.deleteById(VERSION_ID);
        challenges.deleteById(CHALLENGE_ID);
        LocalDateTime now = LocalDateTime.of(2026, 10, 18, 12, 0);
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).createdAt(now).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(VERSION_ID).challengeId(CHALLENGE_ID)
                .versionNumber(1).resultsVisibility(ResultsVisibility.ON_CORRECTION)
                .createdAt(now).build());
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(ATTEMPT_ID).challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID).studentId(STUDENT_ID).courseId(COURSE_ID)
                .attemptNumber(2).status(AttemptStatus.COMPLETED).correctionId(CORRECTION_ID)
                .startedAt(now).completedAt(now.plusMinutes(10)).createdAt(now).build());
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(ATTEMPT_ID)
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("85.00"))
                .idempotencyKey(UUID.randomUUID().toString()).createdBy(STUDENT_ID).createdAt(now).build());
    }

    private static String correction() {
        return "{\"correction_id\":\"" + CORRECTION_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID + "\","
                + "\"status\":\"COMPLETED\",\"verdict\":\"PASSED\",\"quality\":90,"
                + "\"feedback_items\":[{\"source\":\"CASE\",\"severity\":\"INFO\","
                + "\"message\":\"stored correction\"}]}";
    }

    /** A real correction client bound to an isolated fake HTTP server. */
    @TestConfiguration
    static class FeedbackTransportConfiguration {
        @Bean
        FeedbackTransport feedbackTransport(GatewayServiceTokenProvider tokens) {
            RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
            MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
            GatewayPracticalCorrectionClient client = new GatewayPracticalCorrectionClient(builder.build(), tokens,
                    new PracticalChallengeGatewayProperties(null, null, SERVICE_ID, SCOPE), "",
                    "/attempts/{attemptId}/corrections/{correctionId}",
                    "/attempts/{attemptId}/correction/summary", new ObjectMapper());
            return new FeedbackTransport(client, server);
        }

        @Bean
        @Primary
        GatewayPracticalCorrectionClient correctionClient(FeedbackTransport transport) {
            return transport.client();
        }
    }

    private record FeedbackTransport(GatewayPracticalCorrectionClient client, MockRestServiceServer server) {
    }
}
