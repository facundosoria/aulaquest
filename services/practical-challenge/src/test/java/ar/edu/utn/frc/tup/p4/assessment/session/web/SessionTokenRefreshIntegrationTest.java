package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionTokenRefreshService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper", "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:refresh-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SessionTokenRefreshIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final String PUBLIC_BASE = "/api/practical-challenge/public/assessment/sessions";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";

    @Autowired private MockMvc mockMvc;
    @Autowired private ConsentCatalog catalog;
    @Autowired private PairingCodeService pairingCodes;
    @Autowired private AssessmentSessionJpaRepository sessions;
    @Autowired private MutableClock clock;
    @Autowired private MockAttemptDeadlineAdapter deadlines;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private LanguageJpaRepository languages;
    @Autowired private ProfileJpaRepository profiles;
    @Autowired private ChallengeTypeJpaRepository challengeTypes;
    @Autowired private PracticalChallengeJpaRepository challenges;

    private AttemptEntity attempt;
    private DeviceKeyFixture device;
    private String sessionId;

    @TestConfiguration
    static class FixedClockConfig {
        @Bean @Primary MutableClock testClock() { return new MutableClock(START); }
        @Bean ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider authorIdentityProvider() {
            return studentId -> ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity.of("12345678", studentId,
                    null, null);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        clock.set(START);
        attempt = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts).createAttempt("student-1");
        device = new DeviceKeyFixture();
        SessionTestClient.Paired paired = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant)
                .pair(attempt, UUID.randomUUID().toString(), device);
        sessionId = paired.sessionId();
    }

    private String signature(String at) {
        return device.sign(SessionTokenRefreshService.SIGNED_PREFIX + sessionId + "\n" + at);
    }

    private ResultActions refresh(String at, String signedSignature) throws Exception {
        String body = "{\"signed_at\":\"" + at + "\",\"signature\":\"" + signedSignature + "\"}";
        return mockMvc.perform(post(PUBLIC_BASE + "/" + sessionId + "/token/refresh")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String newToken(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString()
                .replaceAll(".*\"session_token\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void publicRefreshReturnsAUsersCredentialAfterDeviceSignature() throws Exception {
        clock.advance(Duration.ofMinutes(5));
        String at = clock.instant().toString();

        ResultActions result = refresh(at, signature(at)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.expires_at").value(START.plus(Duration.ofMinutes(35)).toString()));

        assertThat(newToken(result)).startsWith("mock.assessment.");
        assertThat(sessions.findById(UUID.fromString(sessionId)).orElseThrow().getLastRefreshSignedAt())
                .isEqualTo(Instant.parse(at));
    }

    @Test
    void anInvalidDeviceSignatureIsRejectedWithoutChangingTheSession() throws Exception {
        String at = clock.instant().toString();

        refresh(at, new DeviceKeyFixture().sign("wrong message"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERRORS + "signature-invalid"));

        assertThat(sessions.findById(UUID.fromString(sessionId)).orElseThrow().getLastRefreshSignedAt()).isNull();
    }

    @Test
    void signedAtPreventsReplayAndRefreshCanRecoverAnExpiredJwt() throws Exception {
        clock.advance(Duration.ofMinutes(31));
        String at = clock.instant().toString();

        refresh(at, signature(at)).andExpect(status().isOk());
        refresh(at, signature(at)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERRORS + "signature-invalid"));
    }

    /**
     * Users signs the expiry as the JWT {@code exp}, which has no fraction, and refuses any other
     * instant. The mock issuer answers the expiry it was asked for, so the answer shows what Users
     * would receive.
     */
    @Test
    void aRefreshAtAFractionalInstantAsksForAWholeSecondExpiry() throws Exception {
        clock.advance(Duration.ofMinutes(5).plusMillis(250).plusNanos(123_000));
        String at = clock.instant().toString();

        refresh(at, signature(at)).andExpect(status().isOk())
                .andExpect(jsonPath("$.expires_at").value(START.plus(Duration.ofMinutes(35)).toString()));

        Instant stored = sessions.findById(UUID.fromString(sessionId)).orElseThrow().getTokenExpiresAt();
        assertThat(stored).isEqualTo(START.plus(Duration.ofMinutes(35)));
        assertThat(stored.getNano()).isZero();
    }

    @Test
    void anExchangeAtAFractionalInstantAsksForAWholeSecondExpiry() throws Exception {
        clock.set(START.plusMillis(750).plusNanos(42_000));
        AttemptEntity other = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts)
                .createAttempt("student-2");

        SessionTestClient.Paired paired = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant)
                .pair(other, UUID.randomUUID().toString(), new DeviceKeyFixture());

        Instant stored = sessions.findById(UUID.fromString(paired.sessionId())).orElseThrow().getTokenExpiresAt();
        assertThat(stored).isEqualTo(START.plus(Duration.ofMinutes(30)));
        assertThat(stored.getNano()).isZero();
    }

    @Test
    void theNewCredentialExpiresNoLaterThanDeadlinePlusFlushGrace() throws Exception {
        deadlines.override(attempt.getId(), START.plus(Duration.ofMinutes(20)));
        clock.advance(Duration.ofMinutes(25));
        String at = clock.instant().toString();

        refresh(at, signature(at)).andExpect(status().isOk())
                .andExpect(jsonPath("$.expires_at").value(START.plus(Duration.ofMinutes(30)).toString()));
    }
}
