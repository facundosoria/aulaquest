package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The app reads the consent text before pairing, anonymously.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConsentEndpointTest {

    private static final String URL = "/api/practical-challenge/public/assessment/consent/current";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentCatalog catalog;

    @Test
    void givesTheCurrentTextWithItsHashToAnAnonymousCaller() throws Exception {
        mockMvc.perform(get(URL).header("X-Assessment-Contract", "1.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(catalog.current().version()))
                .andExpect(jsonPath("$.locale").value("es"))
                .andExpect(jsonPath("$.text").value(catalog.current().text()))
                .andExpect(jsonPath("$.text_hash").value(catalog.current().textHash()));
    }

    @Test
    void theContractHeaderIsRequiredLikeOnEveryPublicRoute() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/unsupported-contract-version"));
        mockMvc.perform(get(URL).header("X-Assessment-Contract", "2.0")).andExpect(status().isBadRequest());
    }
}
