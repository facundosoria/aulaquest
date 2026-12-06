package ar.edu.utn.frc.tup.p4.security;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.filter.ForwardedHeaderFilter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SEC-01 / SEC-03 - El filtro de origen con la cadena de filtros real, en modo {@code enforce}.
 *
 * <p>{@code @AutoConfigureMockMvc} registra los {@code FilterRegistrationBean} en su orden, que es lo que se
 * prueba: el de origen ve la IP de la conexion, no la de {@code X-Forwarded-For}.</p>
 */
@SpringBootTest(properties = {
    "app.security.trusted-gateway.mode=enforce",
    "app.security.trusted-gateway.addresses=10.20.30.40"
})
@AutoConfigureMockMvc
class TrustedGatewayFilterIntegrationTest {

    /** La IP del gateway en este test. */
    private static final String GATEWAY_IP = "10.20.30.40";

    /** Una ruta publica, que igual tiene que venir del gateway. */
    private static final String PING = "/api/theoretical-challenge/public/ping";

    /** Una ruta del motor: la que un atacante querria. */
    private static final String ATTEMPTS = "/api/theoretical-challenge/attempts";

    /** El MockMvc con los filtros registrados. */
    @Autowired
    private MockMvc mvc;

    /** Las metricas. */
    @Autowired
    private MeterRegistry registry;

    /** El contexto, para leer el orden de los filtros. */
    @Autowired
    private ApplicationContext context;

    private static RequestPostProcessor from(final String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }

    @Test
    @DisplayName("SEC-01: un pedido desde la IP del gateway pasa")
    void gatewayIsAllowed() throws Exception {
        mvc.perform(get(PING).with(from(GATEWAY_IP)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("pong")));
    }

    @Test
    @DisplayName("SEC-01: un pedido directo con headers del motor recibe 403 sin llegar a la seguridad")
    void directCallImpersonatingTheEngineIsRejected() throws Exception {
        final double before = denied();
        mvc.perform(post(ATTEMPTS).with(from("192.0.2.21"))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST)
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("No tenes permiso para esta operacion"));
        assertThat(denied()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("SEC-03: un X-Forwarded-For con la IP del gateway no engaña al filtro de origen")
    void forwardedForCannotSpoofTheGateway() throws Exception {
        mvc.perform(get(PING).with(from("192.168.50.7")).header("X-Forwarded-For", GATEWAY_IP))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("SEC-03: el ForwardedHeaderFilter sigue registrado, detras del filtro de origen")
    void forwardedHeaderFilterRunsAfterTheOriginCheck() {
        final FilterRegistrationBean<?> origin = context.getBean("trustedGatewayFilter", FilterRegistrationBean.class);
        final FilterRegistrationBean<?> forwarded = context.getBean("forwardedHeaderFilter", FilterRegistrationBean.class);
        assertThat(forwarded.getFilter()).isInstanceOf(ForwardedHeaderFilter.class);
        assertThat(origin.getOrder()).isLessThan(forwarded.getOrder());
    }

    @Test
    @DisplayName("SEC-01: actuator no pasa por el filtro de origen (Prometheus y Eureka)")
    void actuatorIsExempt() throws Exception {
        mvc.perform(get("/actuator/health").with(from("172.18.0.9"))).andExpect(status().isOk());
    }

    private double denied() {
        return registry.counter("teoricos.access.denied", "reason", "untrusted_source").count();
    }
}
