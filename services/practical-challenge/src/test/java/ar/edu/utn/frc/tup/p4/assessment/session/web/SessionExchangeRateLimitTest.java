package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Brute force of the pairing code through the exchange route: every failed request counts
 * (a successful one is given back, S3-HU16), and the limit is per source.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.session.rate-limit.max-requests=3",
        "app.assessment.session.rate-limit.window=PT1M"})
@AutoConfigureMockMvc
class SessionExchangeRateLimitTest {

    private static final Instant START = Instant.parse("2026-10-03T12:00:00Z");

    private static final String URL = "/api/practical-challenge/public/assessment/sessions";

    private static final String GUESS = "{\"code\":\"ZZZZ-ZZZZ\",\"device_public_key\":\"AAAA\"}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MutableClock clock;

    @Autowired
    private PairingCodeService pairingCodes;

    @Autowired
    private ConsentCatalog catalog;

    @Autowired
    private ApplicationContext context;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }

        @Bean
        StudentIdentityProvider authorIdentityProvider() {
            return studentId -> StudentIdentity.of("12345678", studentId, studentId + "@example.edu", null);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(START);
    }

    private ResultActions guess(String source) throws Exception {
        return mockMvc.perform(post(URL).header("X-Principal-Type", "user").header("X-User-Id", "rate-test")
            .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                .header("X-User-Roles", "STUDENT").header("X-Assessment-Contract", "1.0")
                .header("X-Forwarded-For", source)
                .contentType(MediaType.APPLICATION_JSON).content(GUESS));
    }

    @Test
    void manyGuessesFromOneSourceEndInRateLimitedWithRetryAfter() throws Exception {
        for (int i = 0; i < 3; i++) {
            guess("203.0.113.1").andExpect(status().isBadRequest());
        }

        guess("203.0.113.1").andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/rate-limited"))
                .andExpect(jsonPath("$.retry_after_seconds").value(60));
    }

    @Test
    void anotherSourceIsNotAffected() throws Exception {
        for (int i = 0; i < 4; i++) {
            guess("203.0.113.2");
        }

        guess("203.0.113.3").andExpect(status().isBadRequest());
    }

    @Test
    void aForgedLeftmostAddressDoesNotEvadeTheLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            guess("1.1.1." + i + ", 203.0.113.4").andExpect(status().isBadRequest());
        }

        guess("9.9.9.9, 203.0.113.4").andExpect(status().isTooManyRequests());
    }

    @Test
    void theLimitLiftsWhenTheWindowPasses() throws Exception {
        for (int i = 0; i < 4; i++) {
            guess("203.0.113.5");
        }
        clock.advance(Duration.ofSeconds(61));

        guess("203.0.113.5").andExpect(status().isBadRequest());
    }

    @Test
    void theContractCheckComesFirstSoItDoesNotSpendTheAllowance() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post(URL).header("X-Principal-Type", "user").header("X-User-Id", "rate-test")
                .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                            .header("X-User-Roles", "STUDENT").header("X-Forwarded-For", "203.0.113.6")
                            .contentType(MediaType.APPLICATION_JSON).content(GUESS))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/unsupported-contract-version"));
        }

        guess("203.0.113.6").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"));
    }

    @Test
    void aLabBehindOneAddressPairsEveryStudentAndStillLimitsGuesses() throws Exception {
        SessionTestClient client = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant);
        AttemptFixture attempts = new AttemptFixture(context);
        for (int i = 0; i < 6; i++) {
            AttemptEntity attempt = attempts.createAttempt("lab-student-" + i);
            client.exchangeFrom("203.0.113.7", client.issueCode(attempt), UUID.randomUUID().toString(),
                    new DeviceKeyFixture()).andExpect(status().isCreated());
        }

        for (int i = 0; i < 3; i++) {
            guess("203.0.113.7").andExpect(status().isBadRequest());
        }
        guess("203.0.113.7").andExpect(status().isTooManyRequests());
    }
}
