package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.RequestLogFilter;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Verifica que la correlacion de la request que entro siga viaje en las que
 * salen.
 *
 * <p>Sin esto la cadena se corta justo donde empieza a ser dificil de seguir:
 * una operacion que cruza tres servicios aparece como tres cosas sueltas y sin
 * relacion en los logs de cada grupo.</p>
 */
@SpringBootTest
class HttpClientConfigTest {

    private static final String TARGET = "https://fake-gateway/api/something";

    @Autowired
    private RestClient.Builder builder;

    @Autowired
    private Tracer tracer;

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void builderExistsAndHasNoSharedBaseUrl() {
        // Si alguien le pone una baseUrl al bean compartido, cada puerto deja de
        // poder apuntar a su propia direccion.
        assertNotNull(this.builder);
        MockRestServiceServer server = MockRestServiceServer.bindTo(this.builder).build();
        server.expect(requestTo(TARGET)).andRespond(withSuccess());

        this.builder.build().get().uri(TARGET).retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void outgoingCallCarriesIncomingRequestId() {
        MDC.put(RequestLogFilter.MDC_REQUEST_ID, "pedido-123");

        MockRestServiceServer server = MockRestServiceServer.bindTo(this.builder).build();
        server.expect(requestTo(TARGET))
                .andExpect(header(IdentityHeaders.REQUEST_ID, "pedido-123"))
                .andRespond(withSuccess());

        this.builder.build().get().uri(TARGET).retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void outgoingCallContinuesTheCurrentTraceWithAChildSpan() {
        // El traceparent lo escribe Micrometer, no nosotros: la llamada saliente
        // tiene que llevar el MISMO traceId que la request y un span propio.
        Span current = this.tracer.nextSpan().name("request-entrante").start();
        String traceId = current.context().traceId();
        String spanId = current.context().spanId();

        MockRestServiceServer server = MockRestServiceServer.bindTo(this.builder).build();
        server.expect(requestTo(TARGET))
                .andExpect(header("traceparent",
                        matchesPattern("00-" + traceId + "-(?!" + spanId + ")[0-9a-f]{16}-0[01]")))
                .andRespond(withSuccess());

        try (Tracer.SpanInScope ignored = this.tracer.withSpan(current)) {
            this.builder.build().get().uri(TARGET).retrieve().toBodilessEntity();
        } finally {
            current.end();
        }

        server.verify();
    }

    @Test
    void noRequestIdIsInventedWithoutCorrelationInTheMdc() {
        MockRestServiceServer server = MockRestServiceServer.bindTo(this.builder).build();
        server.expect(requestTo(TARGET))
                .andExpect(headerDoesNotExist(IdentityHeaders.REQUEST_ID))
                .andRespond(withSuccess());

        this.builder.build().get().uri(TARGET).retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void callerSuppliedHeaderWins() {
        MDC.put(RequestLogFilter.MDC_REQUEST_ID, "el-del-mdc");

        MockRestServiceServer server = MockRestServiceServer.bindTo(this.builder).build();
        server.expect(requestTo(TARGET))
                .andExpect(header(IdentityHeaders.REQUEST_ID, "el-puesto-a-mano"))
                .andRespond(withSuccess());

        this.builder.build().get()
                .uri(TARGET)
                .header(IdentityHeaders.REQUEST_ID, "el-puesto-a-mano")
                .retrieve()
                .toBodilessEntity();

        server.verify();
    }
}
