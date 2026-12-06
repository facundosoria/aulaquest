package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Guards the 60d7ce9 restriction: without
 * {@code challenge.stubs.enabled=true} the stub paths are not publicly
 * reachable (401 before any stub logic runs).
 */
@SpringBootTest
@AutoConfigureMockMvc
class StubSecurityDisabledTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void stubsAreNotReachableWithoutIdentityWhenDisabled() throws Exception {
        String body = "{\"alumno_id\":\"" + UUID.randomUUID()
                + "\",\"desafio_id\":\"" + UUID.randomUUID()
                + "\",\"curso_id\":\"" + UUID.randomUUID() + "\"}";
        mockMvc.perform(post("/autorizaciones/apertura?modo=APROBAR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }
}
