package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import org.awaitility.Awaitility;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test helper for the always-asynchronous challenge creation: {@code POST /challenges}
 * answers 201 while the template repository is generated in the background, so a test
 * that needs the repository waits for the READY phase through the public status endpoint.
 */
public final class ProvisionedChallenges {

    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";

    private ProvisionedChallenges() {
    }

    /**
     * Waits until the challenge is READY.
     * @param mockMvc the MVC entry point of the test
     * @param challengeId the challenge created with {@code POST /challenges}
     */
    public static void awaitReady(MockMvc mockMvc, String challengeId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "challenges-service");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ping.read");
        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(25))
                .untilAsserted(() -> mockMvc.perform(
                                get("/api/practical-challenge/challenges/" + challengeId + "/provisioning-status")
                                        .headers(headers))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("READY")));
    }
}
