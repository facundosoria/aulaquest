package ar.edu.utn.frc.tup.p4.platform.web;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Error dispatches (unknown routes, filter failures) must answer
 * application/problem+json, never the HTML whitelabel page.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiErrorControllerTest {

    private static final String RUTA_INEXISTENTE = "/api/engine-challenge/public/ruta-inexistente";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unaRutaInexistenteRespondeProblemJsonAunquePidaHtml() throws Exception {
        mockMvc.perform(get(RUTA_INEXISTENTE)
                        .accept(MediaType.TEXT_HTML)
                        .header(IdentityHeaders.REQUEST_ID, "req-err-404"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type")
                        .value("https://tpi.utn.frc/errors/route-not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.instance").value(RUTA_INEXISTENTE))
                .andExpect(jsonPath("$.request_id").value("req-err-404"));
    }

    @Test
    void unaRutaInexistenteRespondeElCodigoDeRutaYLosMiembrosDelContrato() throws Exception {
        mockMvc.perform(get(RUTA_INEXISTENTE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").value(endsWith("Z")))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/route-not-found"));
    }
}