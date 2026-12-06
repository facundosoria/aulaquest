package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyAuthenticator;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequestValidator;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.InMemorySignatureChallengeStore;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.web.GatewayRequestAttemptIdentityAdapter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;

/** Exercises Git authentication through the real JPA-backed session store. */
@DataJpaTest
@Import(SessionStore.class)
class GitProxyAuthenticationStoreIntegrationTest {

    private static final String ATTEMPT = "git-store-attempt";
    private static final String PRIVATE_PATH = "/api/practical-challenge";
    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");

    @Autowired
    private AssessmentSessionJpaRepository sessionRepository;

    @Autowired
    private SessionStore sessionStore;

    @MockitoBean
    private SessionAccessPolicy policy;

    @MockitoBean
    private DeadlineUploadClaimService uploads;

    private final DeviceKeyFixture device = new DeviceKeyFixture();
    private final UUID sessionId = UUID.randomUUID();
    private final UUID installId = UUID.randomUUID();
    private final InMemorySignatureChallengeStore challenges = new InMemorySignatureChallengeStore();
    private GitProxyAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        sessionRepository.deleteAll();
        sessionRepository.saveAndFlush(AssessmentSessionEntity.builder().id(sessionId).attemptId(ATTEMPT)
                .studentId("student-1").activeAttemptId(ATTEMPT).state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE).deviceKeyId(device.keyId()).devicePublicKey(spki(device))
                .installId(installId).appVersion("1.0.0").os("Windows 11")
                .tokenExpiresAt(NOW.plus(Duration.ofMinutes(30))).scopes("GIT,INGEST").createdAt(NOW).build());
        doNothing().when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        AssessmentProperties properties = new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment",
                "unused", 10, Duration.ofHours(1), null, new AssessmentProperties.Session(Duration.ofMinutes(30),
                        Duration.ofMinutes(10), 20, Duration.ofMinutes(2), Set.of(1),
                        new AssessmentProperties.RateLimit(10, Duration.ofMinutes(1), "X-Forwarded-For")), true);
        filter = new GitProxyAuthenticationFilter(new GitSmartRequestValidator(PRIVATE_PATH),
                new GitProxyAuthenticator(sessionStore, policy, challenges, uploads), properties,
                Clock.fixed(NOW, ZoneOffset.UTC), JsonMapper.builder().build(),
                new ContractVersionPolicy(properties), new GatewayRequestAttemptIdentityAdapter());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void authenticatesUsingTheJpaBackedUnlockedSessionRead() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH + "/assessment/git/"
                + sessionId + "/repo.git/info/refs");
        request.setQueryString("service=git-upload-pack");
        request.addHeader("X-Assessment-Contract", "1.0");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.git");
        IssuedSignatureChallenge issued = challenges.issue(sessionId.toString(), ATTEMPT, NOW, Duration.ofSeconds(60));
        request.addHeader(GitProxyAuthenticationFilter.CHALLENGE_HEADER, issued.challengeId());
        request.addHeader(GitProxyAuthenticationFilter.INSTALL_ID_HEADER, installId.toString());
        request.addHeader(GitProxyAuthenticationFilter.DEVICE_PROOF_HEADER, device.sign(issued.challenge()));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(request.getAttribute(GitSessionContext.ATTRIBUTE)).isInstanceOf(GitSessionContext.class)
                .extracting(value -> ((GitSessionContext) value).attemptId()).isEqualTo(ATTEMPT);
    }

    private static String spki(DeviceKeyFixture key) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = Base64.getDecoder().decode(key.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return Base64.getEncoder().encodeToString(encoded);
    }
}
