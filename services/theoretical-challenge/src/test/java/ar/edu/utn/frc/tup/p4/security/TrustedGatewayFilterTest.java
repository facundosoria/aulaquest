package ar.edu.utn.frc.tup.p4.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** SEC-01 - Los tres modos del filtro de origen, sin contexto de Spring. */
class TrustedGatewayFilterTest {

    /** La IP del gateway. */
    private static final String GATEWAY_IP = "10.20.30.40";

    /** Un origen que no es el gateway. */
    private static final String STRANGER = "192.0.2.21";

    /** Las metricas del test. */
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private TrustedGatewayFilter filter(final TrustedGatewayMode mode) {
        final Clock clock = Clock.fixed(Instant.parse("2026-11-16T12:00:00Z"), ZoneOffset.UTC);
        final TrustedSourceMatcher gateway = TrustedSourceMatcher.of(List.of(GATEWAY_IP), clock, Duration.ofMinutes(1));
        final AccessDeniedResponse denied = new AccessDeniedResponse(JsonMapper.builder().build(), clock, registry);
        return new TrustedGatewayFilter(mode, gateway, denied, registry);
    }

    private static MockHttpServletRequest request(final String uri, final String address) {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRemoteAddr(address);
        return request;
    }

    private double denied() {
        return registry.counter("teoricos.access.denied", "reason", "untrusted_source").count();
    }

    @Test
    @DisplayName("SEC-01: enforce corta con 403 al que no es el gateway y no sigue la cadena")
    void enforceRejects() throws Exception {
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final MockFilterChain chain = new MockFilterChain();
        filter(TrustedGatewayMode.ENFORCE).doFilter(request("/api/theoretical-challenge/items", STRANGER), response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(chain.getRequest()).isNull();
        assertThat(denied()).isEqualTo(1);
    }

    @Test
    @DisplayName("SEC-01: enforce deja pasar al gateway sin contarlo como rechazo")
    void enforceAllowsTheGateway() throws Exception {
        final MockFilterChain chain = new MockFilterChain();
        filter(TrustedGatewayMode.ENFORCE).doFilter(request("/api/theoretical-challenge/items", GATEWAY_IP),
                new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(denied()).isZero();
    }

    @Test
    @DisplayName("SEC-01: report deja pasar al que no es el gateway pero lo cuenta")
    void reportCountsButAllows() throws Exception {
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final MockFilterChain chain = new MockFilterChain();
        filter(TrustedGatewayMode.REPORT).doFilter(request("/api/theoretical-challenge/items", STRANGER), response, chain);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(denied()).isEqualTo(1);
    }

    @Test
    @DisplayName("SEC-01: off no mira el origen")
    void offDoesNotLook() throws Exception {
        final MockFilterChain chain = new MockFilterChain();
        filter(TrustedGatewayMode.OFF).doFilter(request("/api/theoretical-challenge/items", STRANGER),
                new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(denied()).isZero();
    }
}
