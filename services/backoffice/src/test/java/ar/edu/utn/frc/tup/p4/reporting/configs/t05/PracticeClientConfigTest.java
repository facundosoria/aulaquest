package ar.edu.utn.frc.tup.p4.reporting.configs.t05;

import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("PracticeClientConfig")
class PracticeClientConfigTest {

    @Mock
    private ManagedRestClientBuilders builders;

    @Mock
    private ServiceTokenProvider tokens;

    private final PracticeClientConfig config = new PracticeClientConfig();

    @Test
    @DisplayName("practiceClient - without a provisioned service client it fails at startup instead of failing every run")
    void practiceClient_serviceClientNotProvisioned_fails() {
        // GIVEN
        when(tokens.isProvisioned()).thenReturn(false);

        // WHEN
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> config.practiceClient(builders, new T01ClientProperties(), new T05ClientProperties(), tokens));

        // THEN
        assertEquals("app.integration.service-client.client-id and client-secret must be set when "
                + "reporting.practice.sync-enabled=true", failure.getMessage());
        verifyNoInteractions(builders);
    }

    @Test
    @DisplayName("practiceClient - with a provisioned service client it builds the client of Practicals")
    void practiceClient_serviceClientProvisioned_buildsTheClient() {
        // GIVEN: a trailing slash in the base paths is not doubled
        when(tokens.isProvisioned()).thenReturn(true);
        when(builders.create()).thenReturn(RestClient.builder());
        T01ClientProperties gateway = new T01ClientProperties();
        gateway.setBaseUrl("http://gateway:8080/");
        T05ClientProperties t05 = new T05ClientProperties();
        t05.setBasePath("/api/practical-challenge/");

        // WHEN
        PracticeClient client = config.practiceClient(builders, gateway, t05, tokens);

        // THEN
        assertNotNull(client.http());
        assertSame(tokens, client.tokens());
    }

    @Test
    @DisplayName("practiceClient - a blank gateway URL and base path build a client with a relative base")
    void practiceClient_blankUrls_stillBuilds() {
        // GIVEN
        when(tokens.isProvisioned()).thenReturn(true);
        when(builders.create()).thenReturn(RestClient.builder());
        T01ClientProperties gateway = new T01ClientProperties();
        gateway.setBaseUrl("");
        T05ClientProperties t05 = new T05ClientProperties();
        t05.setBasePath("");

        // WHEN
        PracticeClient client = config.practiceClient(builders, gateway, t05, tokens);

        // THEN
        assertNotNull(client.http());
    }
}
