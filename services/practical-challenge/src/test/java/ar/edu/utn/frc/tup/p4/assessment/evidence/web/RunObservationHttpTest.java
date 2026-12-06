package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.RunObservationService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TML-003: the run registration route answers the shared 400 problems without echoing the body. */
@WebMvcTest(RunObservationController.class)
@AutoConfigureMockMvc(addFilters = false)
class RunObservationHttpTest {

    private static final UUID SESSION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String URL = "/api/practical-challenge/assessment/sessions/" + SESSION + "/runs";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private RunObservationService service;

    @Test
    void rejectsAnOversizedCommandWithoutEchoingIt() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .requestAttr(SessionPrincipal.ATTRIBUTE, principal())
                        .content(body("run-1", "SECRET_CANARY".repeat(200))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(content().string(not(containsString("SECRET_CANARY"))));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsAnOversizedRunId() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .requestAttr(SessionPrincipal.ATTRIBUTE, principal())
                        .content(body("r".repeat(129), "mvn test")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsAMalformedBodyThroughTheUnreadableHandler() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .requestAttr(SessionPrincipal.ATTRIBUTE, principal())
                        .content("{\"run_id\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/malformed-request-body"));
        verifyNoInteractions(service);
    }

    private SessionPrincipal principal() {
        return new SessionPrincipal(SESSION, "attempt-1", "student-1", "key", "spki",
                Set.of(SessionScope.INGEST));
    }

    private String body(String runId, String command) {
        return "{\"run_id\":\"" + runId + "\",\"kind\":\"TEST\",\"toolchain_alias\":\"maven\","
                + "\"image_digest\":\"sha256:abc\",\"command\":\"" + command + "\",\"exit_code\":0,"
                + "\"duration_ms\":10,\"terminated_by\":\"EXIT\"}";
    }
}
