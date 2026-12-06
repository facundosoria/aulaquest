package ar.edu.utn.frc.tup.p4.web;

import ar.edu.utn.frc.tup.p4.job.JwksRefreshJob;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(JwksStatusController.class)
class JwksStatusControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwksRefreshJob job;

    @Test
    void exposesJwksStatus() throws Exception {
        when(job.status()).thenReturn(new JwksRefreshJob.Status(
                "ok", 2, List.of("kid-1", "kid-2"), "2026-09-19T00:00:00Z"));

        mockMvc.perform(get("/api/practical-challenge/jwks-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("practical-challenge-service"))
                .andExpect(jsonPath("$.result").value("ok"))
                .andExpect(jsonPath("$.keys").value(2))
                .andExpect(jsonPath("$.kids[0]").value("kid-1"))
                .andExpect(jsonPath("$.kids[1]").value("kid-2"))
                .andExpect(jsonPath("$.updated_at").value("2026-09-19T00:00:00Z"));
    }
}
