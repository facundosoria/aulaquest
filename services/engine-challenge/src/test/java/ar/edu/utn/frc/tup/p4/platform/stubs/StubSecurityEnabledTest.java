package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.nullValue;

import java.util.UUID;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.TestPropertySource;

/**
 * FOLLOW-UP (demo-only, delete with the conditional stub permitAll in
 * {@code SecurityConfig} once the Gateway fronts the stubs): with
 * {@code challenge.stubs.enabled=true} the HU04 stubs stay publicly
 * reachable without identity headers, as before 60d7ce9.
 */
@SpringBootTest(classes = {ChallengeWebFixture.class, RoadmapAuthorizationStubController.class},
        properties = {"spring.profiles.active=dev", "challenge.stubs.enabled=true",
                "spring.datasource.driver-class-name=org.h2.Driver"})
@TestPropertySource(locations = "classpath:application.properties")
@AutoConfigureMockMvc
class StubSecurityEnabledTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void stubsAreReachableWithoutIdentityWhenEnabled() throws Exception {
        String body = "{\"alumno_id\":\"" + UUID.randomUUID()
                + "\",\"desafio_id\":\"" + UUID.randomUUID()
                + "\",\"curso_id\":\"" + UUID.randomUUID() + "\"}";
        mockMvc.perform(post("/autorizaciones/apertura?modo=APROBAR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    @Test
    void roadmapEligibilityStubIsReachableAndReturnsEligibleWhenApproved() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        mockMvc.perform(get("/api/roadmap/courses/" + courseId + "/students/" + studentId + "/nodes/" + nodeId
                + "/eligibility?modo=APROBAR")
                        .header("X-User-Id", studentId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.reason").value(nullValue()));
    }

    @Test
    void roadmapEligibilityStubReturnsIneligibleWhenRejected() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        mockMvc.perform(get("/api/roadmap/courses/" + courseId + "/students/" + studentId + "/nodes/" + nodeId
                + "/eligibility?modo=RECHAZAR&reason=prerequisite_pending")
                        .header("X-User-Id", studentId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("prerequisite_pending"));
    }

    @Test
    void aRejectionWithoutAReasonFallsBackToThePrerequisiteOne() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        mockMvc.perform(get("/api/roadmap/courses/" + courseId + "/students/" + studentId + "/nodes/" + nodeId
                + "/eligibility?modo=RECHAZAR")
                        .header("X-User-Id", studentId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("prerequisite_pending"));
    }

    @Test
    void theLegacyAuthorizationEndpointRefusesWhenTheStubRejects() throws Exception {
        String body = "{\"alumno_id\":\"" + UUID.randomUUID()
                + "\",\"desafio_id\":\"" + UUID.randomUUID()
                + "\",\"curso_id\":\"" + UUID.randomUUID() + "\"}";
        mockMvc.perform(post("/autorizaciones/apertura?modo=RECHAZAR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.motivo").value("SIN_VIDAS_DISPONIBLES"));
    }

    @Test
    void aCutShortSlowModeStillAnswersAndKeepsTheInterruptFlag() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        Thread.currentThread().interrupt();
        try {
            mockMvc.perform(get("/api/roadmap/courses/" + courseId + "/students/" + studentId + "/nodes/" + nodeId
                            + "/eligibility?modo=DEMORA")
                            .header("X-User-Id", studentId.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.eligible").value(true));

            assertThat(Thread.interrupted())
                    .as("the simulated delay must not swallow the interrupt flag")
                    .isTrue();
        } finally {
            Thread.interrupted();
        }
    }
}
