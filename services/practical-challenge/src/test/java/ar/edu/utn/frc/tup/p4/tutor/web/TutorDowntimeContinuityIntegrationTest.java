package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end BDD scenarios for US #393 (tasks #2009 and #2010): workspace
 * operations and submission keep working after an AI tutor (Tema 07) call has
 * already failed, and the tutor works again once it recovers.
 *
 * <p>The scenarios are sequential: the tutor failure is answered before the
 * workspace or submission calls. They deliberately do not cover a tutor call
 * still in flight on the same attempt; the ledger concurrency suites cover it.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.tutor.client=http",
        "app.client-id=practical-challenge-service",
        "app.client-secret=tutor-test-secret",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
@SuppressWarnings("PMD.CommentSize")
class TutorDowntimeContinuityIntegrationTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";
    private static final String INTERACTIONS_PATH = "/api/llm/tutor/interactions";
    private static final String CONVERSATION_ID = "c7d2e3f4-1234-5678-9abc-def012345678";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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

    @MockitoBean
    private PracticalChallengeCatalog challengeCatalog;

    @MockitoBean
    private InstructorTestFilesProvider testFilesProvider;

    @DynamicPropertySource
    static void gatewayLocation(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", wireMock::baseUrl);
    }

    @BeforeEach
    void setUp() {
        when(challengeCatalog.typeOf(any())).thenReturn(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        when(testFilesProvider.fetchTestFiles(any())).thenReturn(List.of(FileContent.builder()
                .path("src/test/java/SumaTest.java")
                .content("class SumaTest { @org.junit.jupiter.api.Test void suma() { assertEquals(3, 1 + 2); } }")
                .build()));
        wireMock.stubFor(WireMock.post(urlEqualTo("/api/users/public/auth/token"))
                .willReturn(okJson("{\"access_token\":\"tutor-test-token\",\"expires_in\":300}")));
    }

    /**
     * CA1: When the AI tutor is unavailable, the student receives a
     * non-blocking notification and can continue working in the IDE.
     */
    @Test
    void ideAndWorkspaceRemainOperationalWhenTutorIsUnavailable() throws Exception {
        String studentId = UUID.randomUUID().toString();
        AttemptEntity attempt = createAttempt(studentId);
        String attemptId = attempt.getId();

        wireMock.stubFor(WireMock.post(urlPathEqualTo(INTERACTIONS_PATH))
                .willReturn(aResponse().withStatus(503)));

        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/tutor/messages")
                        .headers(user(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Can you help me?\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("The AI tutor is temporarily unavailable"));

        mockMvc.perform(get(ATTEMPTS + "/" + attemptId + "/workspace/files")
                        .headers(user(studentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/workspace/sync")
                        .headers(user(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"template/Main.java\","
                                + "\"content\":\"class Main { int x = 10; }\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commit_sha").exists())
                .andExpect(jsonPath("$.branch").value("main"));

        mockMvc.perform(get(ATTEMPTS + "/" + attemptId + "/workspace/versions")
                        .headers(user(studentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    /**
     * CA2: The attempt submission proceeds normally and is not rejected
     * when the tutor is unavailable or unused.
     */
    @Test
    void submissionProceedsNormallyWithoutTutorOrDuringTutorDowntime() throws Exception {
        String studentId = UUID.randomUUID().toString();
        AttemptEntity attempt = createAttempt(studentId);
        String attemptId = attempt.getId();

        wireMock.stubFor(WireMock.post(urlPathEqualTo(INTERACTIONS_PATH))
                .willReturn(aResponse().withStatus(503)));

        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/submit")
                        .headers(user(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"template/Main.java\","
                                + "\"content\":\"class Main { int x = 42; }\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId))
                .andExpect(jsonPath("$.status").exists())
                .andExpect(jsonPath("$.commit_sha").exists())
                .andExpect(jsonPath("$.submission_datetime").exists());
    }

    /**
     * CA3: When the tutor recovers, assistance resumes without restarting
     * or resetting the student's resolution.
     */
    @Test
    void tutorAssistanceResumesWhenServiceRecoversWithoutResettingWork() throws Exception {
        String studentId = UUID.randomUUID().toString();
        AttemptEntity attempt = createAttempt(studentId);
        String attemptId = attempt.getId();

        wireMock.stubFor(WireMock.post(urlPathEqualTo(INTERACTIONS_PATH))
                .willReturn(aResponse().withStatus(503)));

        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/tutor/messages")
                        .headers(user(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Help while down\"}"))
                .andExpect(status().isBadGateway());

        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/workspace/sync")
                        .headers(user(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"template/Main.java\","
                                + "\"content\":\"class Main { int preserved = 99; }\"}]}"))
                .andExpect(status().isOk());

        wireMock.stubFor(WireMock.post(urlPathEqualTo(INTERACTIONS_PATH)).atPriority(1)
                .willReturn(okJson(providerResponse("completed", "Think about loop bounds."))));

        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/tutor/messages")
                        .headers(user(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Help after recovery\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Think about loop bounds."))
                .andExpect(jsonPath("$.state").value("completed"))
                .andExpect(jsonPath("$.conversation_id").value(CONVERSATION_ID));

        mockMvc.perform(get(ATTEMPTS + "/" + attemptId + "/workspace/files")
                        .headers(user(studentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.path == 'template/Main.java')].content")
                        .value("class Main { int preserved = 99; }"));
    }

    private AttemptEntity createAttempt(String studentId) {
        LanguageEntity language = languageRepository.findById("java")
                .orElseGet(() -> languageRepository.save(
                        LanguageEntity.builder().id("java").name("JAVA").build()));
        ProfileEntity profile = profileRepository.save(ProfileEntity.builder()
                .id(UUID.randomUUID().toString())
                .name("java-input-output")
                .language(language)
                .version(1)
                .active(true)
                .build());
        ChallengeTypeEntity challengeType = challengeTypeRepository.save(ChallengeTypeEntity.builder()
                .id(UUID.randomUUID().toString())
                .profile(profile)
                .modificationDatetime(Instant.now())
                .version(1)
                .active(true)
                .allowMultifile(true)
                .build());
        PracticalChallengeEntity challenge = challengeRepository.save(PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(TEST_ORGANIZATION_ID)
                .challengeId("demo-sum")
                .challengeType(challengeType)
                .statement("Read two numbers and print their sum.")
                .repositoryUrl("https://github.com/org/challenge")
                .versionCommitSha("abc123")
                .creationDatetime(Instant.now())
                .version(1)
                .build());
        return attemptRepository.save(AttemptEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(TEST_ORGANIZATION_ID)
                .practicalChallenge(challenge)
                .repositoryUrl("https://github.com/org/attempt")
                .creationDatetime(Instant.now())
                .studentId(studentId)
                .studentLegajo("12345678")
                .authorLogin("test-login")
                .authorEmail("test@example.edu")
                .courseCohortId(UUID.randomUUID().toString())
                .build());
    }

    private String providerResponse(String state, String answer) throws JsonProcessingException {
        return objectMapper.writeValueAsString(Map.of(
                "message", answer, "state", state, "conversacion_id", CONVERSATION_ID));
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
