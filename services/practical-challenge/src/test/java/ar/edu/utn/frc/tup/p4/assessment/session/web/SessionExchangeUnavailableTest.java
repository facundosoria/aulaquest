package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessToken;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenIssuerPort;
import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredGitRemoteAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.support.ConsentFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The production remote adapter is selected when mocks are off; other pending assessment
 * rules still fail closed and roll the pairing-code consumption back.
 */
@SpringBootTest(properties = {"app.assessment.mock.enabled=false",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.gateway-url=https://gateway.example.test", "app.api.public-path=/api/practical-challenge/public"})
@AutoConfigureMockMvc
class SessionExchangeUnavailableTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ConsentCatalog catalog;

    @Autowired
    private PairingCodeService pairingCodes;

    @Autowired
    private PairingCodeJpaRepository codeRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @MockitoBean
    private EnvironmentEligibilityPort eligibility;

    @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS)
    private AttemptDeadlinePort deadlines;

    @MockitoBean
    private AttemptClosePort closes;

    @MockitoBean
    private ChallengeEnvironmentPort challengeEnvironment;

    @MockitoBean
    private StudentIdentityProvider studentIdentityProvider;

    @MockitoBean
    private AssessmentAccessTokenIssuerPort accessTokens;

    private static String spki(DeviceKeyFixture device) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(encoded);
    }

    @Test
    void selectsExactlyOneConfiguredProductionGitRemote() {
        assertThat(context.getBeansOfType(GitRemotePort.class)).hasSize(1);
        assertThat(context.getBean(GitRemotePort.class)).isInstanceOf(ConfiguredGitRemoteAdapter.class);
    }

    @Test
    void aValidExchangeUsesTheConfiguredGitRemote() throws Exception {
        when(eligibility.isEligible(any())).thenReturn(true);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(Instant.now().plusSeconds(3600)));
        when(challengeEnvironment.stackOf(any())).thenReturn(
                java.util.Map.of("schema_version", 1, "toolchains", java.util.List.of()));
        when(challengeEnvironment.aiPolicyOf(any())).thenReturn("SOCRATIC_TUTOR");
        when(accessTokens.issue(any(), any(), any())).thenAnswer(invocation -> new AssessmentAccessToken(
                "test-assessment-jwt", "Bearer", invocation.getArgument(2), "test-jti"));
        when(studentIdentityProvider.studentIdentityFor(any())).thenAnswer(invocation -> {
            String studentId = invocation.getArgument(0);
            return StudentIdentity.of("12345678", studentId, studentId + "@example.edu", null);
        });
        AttemptEntity attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        String code = issueCode(attempt);
        DeviceKeyFixture device = new DeviceKeyFixture();
        String body = "{\"code\":\"" + code + "\",\"device_public_key\":\"" + spki(device)
                + "\",\"install_id\":\"" + UUID.randomUUID() + "\",\"app_version\":\"1.0.0\",\"os\":\"Windows 11\","
                + "\"consent\":" + ConsentFixture.json(catalog, Instant.now().minusSeconds(60)) + "}";

        String sessionId = mockMvc.perform(post("/api/practical-challenge/public/assessment/sessions")
                        .header("X-Principal-Type", "user").header("X-User-Id", "student-1")
                            .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                        .header("X-User-Roles", "STUDENT")
                        .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.repo.branch").value("main"))
                .andExpect(jsonPath("$.repo.url").value(org.hamcrest.Matchers.matchesPattern(
                        "https://gateway\\.example\\.test/api/practical-challenge/assessment/git/"
                                + "[0-9a-f-]{36}/repo\\.git")))
                .andReturn().getResponse().getContentAsString().replaceAll(
                        ".*\"session_id\":\"([^\"]+)\".*", "$1");

        assertThat(sessionId).matches("[0-9a-f-]{36}");
        PairingCodeEntity row = codeRepository.findAll().stream()
                .filter(found -> attempt.getId().equals(found.getAttemptId())).findFirst().orElseThrow();
        assertThat(row.getConsumedAt()).isNotNull();
    }

    @Test
    void theExchangeAnswers503AndTheCodeIsNotBurnt() throws Exception {
        when(eligibility.isEligible(any())).thenReturn(true);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(Instant.now().plusSeconds(3600)));
        when(challengeEnvironment.stackOf(any())).thenThrow(
                new AssessmentUnavailableException("the challenge environment (T02)"));
        AttemptEntity attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        String code = issueCode(attempt);
        DeviceKeyFixture device = new DeviceKeyFixture();
        String body = "{\"code\":\"" + code + "\",\"device_public_key\":\"" + spki(device)
                + "\",\"install_id\":\"" + UUID.randomUUID() + "\",\"app_version\":\"1.0.0\",\"os\":\"Windows 11\","
                + "\"consent\":" + ConsentFixture.json(catalog, Instant.now().minusSeconds(60)) + "}";

        mockMvc.perform(post("/api/practical-challenge/public/assessment/sessions")
                        .header("X-Principal-Type", "user").header("X-User-Id", "student-1")
                        .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                        .header("X-User-Roles", "STUDENT")
                        .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/assessment-not-configured"));

        PairingCodeEntity row = codeRepository.findAll().stream()
                .filter(found -> attempt.getId().equals(found.getAttemptId())).findFirst().orElseThrow();
        assertThat(row.getConsumedAt()).isNull();
    }

    @Test
    void aMisconfiguredNodeToolchainAnswers503NamingTheSettingAndTheCodeIsNotBurnt() throws Exception {
        String setting = "app.assessment.stack.languages.typescript.image";
        when(eligibility.isEligible(any())).thenReturn(true);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(Instant.now().plusSeconds(3600)));
        when(challengeEnvironment.stackOf(any())).thenThrow(new AssessmentMisconfiguredException(
                setting, "is invalid: it must be pinned by digest as <name>@sha256:<64 hex>"));
        AttemptEntity attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        String code = issueCode(attempt);
        DeviceKeyFixture device = new DeviceKeyFixture();
        String body = "{\"code\":\"" + code + "\",\"device_public_key\":\"" + spki(device)
                + "\",\"install_id\":\"" + UUID.randomUUID() + "\",\"app_version\":\"1.0.0\",\"os\":\"Windows 11\","
                + "\"consent\":" + ConsentFixture.json(catalog, Instant.now().minusSeconds(60)) + "}";

        String answer = mockMvc.perform(post("/api/practical-challenge/public/assessment/sessions")
                        .header("X-Principal-Type", "user").header("X-User-Id", "student-1")
                        .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                        .header("X-User-Roles", "STUDENT")
                        .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/assessment-not-configured"))
                .andReturn().getResponse().getContentAsString();

        assertThat(answer).contains(setting).doesNotContain("sha256:0123");
        PairingCodeEntity row = codeRepository.findAll().stream()
                .filter(found -> attempt.getId().equals(found.getAttemptId())).findFirst().orElseThrow();
        assertThat(row.getConsumedAt()).isNull();
    }

    private String issueCode(AttemptEntity attempt) {
        try (var identity = TestRequestIdentity.service(attempt.getOrganizationId())) {
            return pairingCodes.issue(attempt.getId(), "student-1").code();
        }
    }
}
