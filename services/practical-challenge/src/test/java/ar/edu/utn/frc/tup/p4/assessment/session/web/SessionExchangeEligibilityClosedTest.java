package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredEligibilityAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.ConsentFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With the mocks off and no eligibility setting (the default), the real eligibility adapter
 * is wired and the exchange answers 503 naming GIT-013, never 200, even when the Git remote
 * would answer. The adapter is spied only to let the pairing code be issued first.
 */
@SpringBootTest(properties = "app.assessment.pairing-pepper-ref=inline:test-pepper")
@AutoConfigureMockMvc
class SessionExchangeEligibilityClosedTest {

    @TestConfiguration
    static class AuthorIdentityConfig {

        @Bean
        StudentIdentityProvider authorIdentityProvider() {
            return studentId -> StudentIdentity.of("12345678", studentId, null, null);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentCatalog catalog;

    @Autowired
    private PairingCodeService pairingCodes;

    @Autowired
    private PairingCodeJpaRepository codeRepository;

    @Autowired
    private AssessmentSessionJpaRepository sessionRepository;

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

    @MockitoSpyBean
    private EnvironmentEligibilityPort eligibility;

    @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS)
    private AttemptDeadlinePort deadlines;

    @MockitoBean
    private AttemptClosePort closes;

    @MockitoBean
    private GitRemotePort gitRemote;

    private static String spki(DeviceKeyFixture device) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(encoded);
    }

    @Test
    void theDefaultEligibilityIsTheRealFailClosedAdapter() {
        assertThat(org.springframework.aop.framework.AopProxyUtils.ultimateTargetClass(eligibility))
                .isEqualTo(ConfiguredEligibilityAdapter.class);
    }

    @Test
    void theExchangeRechecksEligibilityAndDeniesAnUnboundAttemptBeforeCreatingASession() throws Exception {
        AttemptEntity attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(Instant.now().plusSeconds(3600)));
        when(gitRemote.remoteFor(any())).thenReturn(new GitRemote("https://proxy.example/git/x", "main"));
        // Issuing the code also consults eligibility, so let that one call through the spy.
        doReturn(true).when(eligibility).isEligible(any());
        String code;
        try (var identity = TestRequestIdentity.service(attempt.getOrganizationId())) {
            code = pairingCodes.issue(attempt.getId(), "student-1").code();
        }
        reset(eligibility);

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
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/environment-not-eligible"));

        PairingCodeEntity row = codeRepository.findAll().stream()
                .filter(found -> attempt.getId().equals(found.getAttemptId())).findFirst().orElseThrow();
        assertThat(row.getConsumedAt()).isNull();
        assertThat(sessionRepository.findAll()).isEmpty();
    }
}
