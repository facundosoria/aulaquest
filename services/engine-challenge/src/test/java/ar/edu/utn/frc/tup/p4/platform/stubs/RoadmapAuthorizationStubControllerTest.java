package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.platform.stubs.dto.AttemptOpeningRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityEnvelope;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Unit tests for {@link RoadmapAuthorizationStubController}. */
class RoadmapAuthorizationStubControllerTest {

    private static final UUID COURSE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final RoadmapAuthorizationStubController controller = new RoadmapAuthorizationStubController();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
            .addPlaceholderValue("app.api.stub-roadmap-path", "/api/roadmap")
            .build();

    @Test
    void eligibilityApprovesByDefaultAndReportsCourseSection() throws Exception {
        mvc.perform(get("/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility",
                        COURSE_ID, STUDENT_ID, NODE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.course_section_id").value("00000000-0000-4000-8000-0000000c5ec0"));
    }

    @Test
    void eligibilityRejectsWithDefaultOrCustomReason() {
        ResponseEntity<RoadmapEligibilityEnvelope> defaultReject = controller.consultarElegibilidad(
                COURSE_ID, STUDENT_ID, NODE_ID, null, "RECHAZAR", "  ");
        assertThat(defaultReject.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(defaultReject.getBody().data().eligible()).isFalse();
        assertThat(defaultReject.getBody().data().reason()).isEqualTo("prerequisite_pending");

        ResponseEntity<RoadmapEligibilityEnvelope> customReject = controller.consultarElegibilidad(
                COURSE_ID, STUDENT_ID, NODE_ID, STUDENT_ID, "rechazar", "date_restricted");
        assertThat(customReject.getBody().data().eligible()).isFalse();
        assertThat(customReject.getBody().data().reason()).isEqualTo("date_restricted");
    }

    @Test
    void legacyAuthorizationEndpointApprovesAndRejects() throws Exception {
        String body = "{\"alumno_id\":\"" + STUDENT_ID + "\",\"desafio_id\":\"" + NODE_ID
                + "\",\"curso_id\":\"" + COURSE_ID + "\"}";

        mvc.perform(post("/autorizaciones/apertura")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alumno_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.desafio_id").value(NODE_ID.toString()));

        mvc.perform(post("/autorizaciones/apertura?modo=RECHAZAR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.motivo").value("SIN_VIDAS_DISPONIBLES"));
    }

    @Test
    void delayModePreservesInterruptFlagOnBothEndpoints() {
        Thread.currentThread().interrupt();
        try {
            assertThat(controller.consultarElegibilidad(
                    COURSE_ID, STUDENT_ID, NODE_ID, null, "DEMORA", null)
                    .getBody().data().eligible()).isTrue();
            assertThat(Thread.interrupted()).isTrue();

            Thread.currentThread().interrupt();
            assertThat(controller.solicitarAutorizacionApertura(
                    new AttemptOpeningRequest(STUDENT_ID, NODE_ID, COURSE_ID), "DEMORA")
                    .getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(Thread.interrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }
}
