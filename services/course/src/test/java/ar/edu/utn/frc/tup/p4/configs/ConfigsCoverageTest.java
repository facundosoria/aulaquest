package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ConfigsCoverageTest {

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void httpClientConfigBeansAndInterceptors() throws Exception {
        HttpClientConfig config = new HttpClientConfig();
        assertNotNull(config.restClientBuilder());
        assertNotNull(config.backofficeRestClient(RestClient.builder(), "http://gateway:8080"));
        assertNotNull(config.gatewayRestClient(RestClient.builder(), "http://gateway:8080"));

        java.lang.reflect.Method copyHeaderMethod = HttpClientConfig.class.getDeclaredMethod(
                "copyHeader", HttpServletRequest.class, org.springframework.http.HttpRequest.class, String.class);
        copyHeaderMethod.setAccessible(true);

        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("traceparent", "00-12345-67890-01");
        org.springframework.mock.http.client.MockClientHttpRequest outgoing =
                new org.springframework.mock.http.client.MockClientHttpRequest();

        copyHeaderMethod.invoke(config, incoming, outgoing, "traceparent");
        assertEquals("00-12345-67890-01", outgoing.getHeaders().getFirst("traceparent"));

        copyHeaderMethod.invoke(config, incoming, outgoing, "missing-header");
        assertNull(outgoing.getHeaders().getFirst("missing-header"));
    }

    @Test
    void strictSectionSettingsPayloadHandlerCoverage() {
        StrictSectionSettingsPayloadHandler handler = new StrictSectionSettingsPayloadHandler();
        assertNotNull(handler.strictSectionSettingsCustomizer());

        assertTrue(StrictSectionSettingsPayloadHandler.isStrict(SectionSettingsRequestDto.class));
        assertFalse(StrictSectionSettingsPayloadHandler.isStrict(null));
        assertFalse(StrictSectionSettingsPayloadHandler.isStrict(String.class));

        tools.jackson.core.JsonParser mockParser = org.mockito.Mockito.mock(tools.jackson.core.JsonParser.class);

        assertFalse(handler.handleUnknownProperty(null, mockParser, null, String.class, "unknownProp"));
        assertFalse(handler.handleUnknownProperty(null, mockParser, null, "a plain string instance", "unknownProp"));

        assertThrows(UnrecognizedPropertyException.class, () ->
                handler.handleUnknownProperty(null, mockParser, null, SectionSettingsRequestDto.class, "unknownProp"));
    }

    @Test
    void gitProviderPropertiesCoverage() {
        GitProviderProperties props = new GitProviderProperties();
        assertEquals("GITHUB", props.getDefaultProvider());
        props.setDefaultProvider("GITLAB");
        assertEquals("GITLAB", props.getDefaultProvider());

        assertNotNull(props.getProviders());
        assertEquals("https://api.github.com", props.resolveApiBaseUrl("github"));
        assertEquals("https://api.github.com", props.resolveApiBaseUrl("unknown"));
        assertEquals("https://api.github.com", props.resolveApiBaseUrl(null));

        props.setProviders(null);
        assertEquals("https://api.github.com", props.resolveApiBaseUrl("github"));

        Map<String, GitProviderProperties.ProviderConfig> map = new HashMap<>();
        GitProviderProperties.ProviderConfig cfg = new GitProviderProperties.ProviderConfig();
        cfg.setApiBaseUrl("   ");
        map.put("github", cfg);
        props.setProviders(map);
        assertEquals("https://api.github.com", props.resolveApiBaseUrl("github"));

        cfg.setApiBaseUrl("https://my-github.corp");
        assertEquals("https://my-github.corp", props.resolveApiBaseUrl("github"));
        assertEquals("https://my-github.corp", cfg.getApiBaseUrl());
    }
}
