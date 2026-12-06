package com.utn.tpi.roadmap.clients.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Uses the configured Gateway and service identity; fails safely for the bootstrap coordinator. */
class HttpDynamicParameterClientTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
    private final ParCatalogProperties properties = new ParCatalogProperties("http://gateway",
            "/api/backoffice/parameters", Duration.ofMinutes(5), Duration.ofSeconds(30), 50, "backoffice-service",
            "backoffice.parameters.read", Duration.ofSeconds(2));

    @Test
    void readsRawVersionedValuesWithAnOrganizationlessServiceToken() {
        when(tokens.token("backoffice-service", java.util.List.of("backoffice.parameters.read"), null, null)).thenReturn("test-only-token");
        server.expect(requestTo("http://gateway/api/backoffice/parameters"))
                .andExpect(header("Authorization", "Bearer test-only-token"))
                .andRespond(withSuccess("""
                        [{"key":"t10.rules.max_depth","value":3,"version":9,"parameter_type":"SYSTEM","status":"ACTIVE"}]
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        var row = client().currentValues().get(0);
        assertThat(row.path("version").longValue()).isEqualTo(9);
        assertThat(row.path("value").isIntegralNumber()).isTrue();
        server.verify();
    }

    @Test
    void unavailableTokenDoesNotMakeAnAnonymousHttpRequest() {
        when(tokens.token("backoffice-service", java.util.List.of("backoffice.parameters.read"), null, null))
                .thenThrow(new ServiceTokenUnavailableException());
        assertThatThrownBy(() -> client().currentValues()).isInstanceOf(ParUnavailableException.class);
        server.verify();
    }

    @Test
    void rejectsMalformedOrNonArrayResponse() {
        when(tokens.token("backoffice-service", java.util.List.of("backoffice.parameters.read"), null, null)).thenReturn("test-only-token");
        server.expect(requestTo("http://gateway/api/backoffice/parameters"))
                .andRespond(withSuccess("{}", org.springframework.http.MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client().currentValues()).isInstanceOf(ParUnavailableException.class);
        server.verify();
    }

    @Test
    void wrapsTransportFailureForFactoryFallback() {
        when(tokens.token("backoffice-service", java.util.List.of("backoffice.parameters.read"), null, null)).thenReturn("test-only-token");
        server.expect(requestTo("http://gateway/api/backoffice/parameters")).andRespond(withServerError());
        assertThatThrownBy(() -> client().currentValues()).isInstanceOf(ParUnavailableException.class);
        server.verify();
    }

    /** Creates the adapter only after the mock server bound its request factory. */
    private HttpDynamicParameterClient client() {
        return new HttpDynamicParameterClient(builder, properties, tokens, new ObjectMapper());
    }
}
