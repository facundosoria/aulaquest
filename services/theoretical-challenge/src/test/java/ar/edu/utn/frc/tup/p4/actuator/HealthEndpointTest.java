package ar.edu.utn.frc.tup.p4.actuator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifica el contrato del health que publicamos.
 *
 * <p>Eureka usa este endpoint para decidir si estamos vivos
 * ({@code eureka.client.healthcheck.enabled}), asi que si deja de responder 200
 * con UP el servicio desaparece del registro y nadie nos puede llamar.</p>
 *
 * <p>Los dos ultimos tests cuidan que el health no cuente de mas. Vivimos en
 * {@code backend_net} junto a los otros trece servicios, y el detalle del health
 * dice que base usamos, si Flyway corrio y cuanto disco queda.</p>
 *
 * <p>El MockMvc viene inyectado y no armado a mano, asi corre con la cadena de
 * seguridad real. Antes se construia sin ella, de modo que estos tests no
 * probaban que el health siguiera siendo alcanzable sin identidad -- que es
 * justo lo que Eureka necesita.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class HealthEndpointTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthRespondsOkWithStatusUp() throws Exception {
        this.mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void healthDoesNotPublishComponentDetails() throws Exception {
        this.mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    void infoIsExposedBecauseWeAskedForIt() throws Exception {
        // Distingue nuestra lista de exposicion del default de Spring Boot, que
        // publica solo health. Si alguien borra la property, esto se pone rojo.
        this.mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
    }

    @Test
    void endpointsWeDoNotExposeAreNotPublished() throws Exception {
        this.mockMvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
        this.mockMvc.perform(get("/actuator/beans")).andExpect(status().isNotFound());
        this.mockMvc.perform(get("/actuator/configprops")).andExpect(status().isNotFound());
    }
}
