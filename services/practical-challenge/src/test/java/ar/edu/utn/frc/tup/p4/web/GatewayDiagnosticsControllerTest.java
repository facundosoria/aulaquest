package ar.edu.utn.frc.tup.p4.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(GatewayDiagnosticsController.class)
class GatewayDiagnosticsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void whoAmIExposesIdentityPropagatedByGateway() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/whoami")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "user-1")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.REQUEST_ID, "req-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("practical-challenge-service"))
                .andExpect(jsonPath("$.path").value("/api/practical-challenge/whoami"))
                .andExpect(jsonPath("$.received_headers.X-User-Id").value("user-1"))
                .andExpect(jsonPath("$.received_headers.X-Request-Id").value("req-1"))
                .andExpect(jsonPath("$.authorities").isEmpty());
    }

    @Test
    void whoAmIWithoutIdentityDoesNotFail() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").isEmpty())
                .andExpect(jsonPath("$.authorities").isEmpty());
    }

    @Test
    void internalIsPublishedUnderPrivatePath() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/internal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.path").value("/api/practical-challenge/internal"));
    }
}
