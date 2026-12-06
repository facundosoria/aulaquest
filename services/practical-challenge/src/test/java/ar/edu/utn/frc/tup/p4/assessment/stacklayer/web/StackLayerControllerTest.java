package ar.edu.utn.frc.tup.p4.assessment.stacklayer.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerBlob;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerService;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerEntry;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerUnavailableException;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = StackLayerController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class, StackLayerWebConfiguration.class})
class StackLayerControllerTest {

    private static final UUID SESSION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String ATTEMPT_ID = "attempt-1";
    private static final String BASE_URL = "/api/practical-challenge/assessment/sessions/" + SESSION_ID + "/stack-layer";
    private static final String VALID_SHA = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StackLayerService service;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private SessionPrincipal principal(UUID sessionId) {
        return new SessionPrincipal(sessionId, ATTEMPT_ID, "student-1", "key", "spki",
                Set.of(SessionScope.INGEST));
    }

    private MockHttpServletRequestBuilder authedGet(String url, UUID sessionId) {
        return get(url)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "assessment")
                .header(IdentityHeaders.ATTEMPT_ID, ATTEMPT_ID)
                .header(IdentityHeaders.USER_ID, "student-1")
                .header(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.ingest")
                .header("X-Assessment-Contract", "1.0")
                .requestAttr(SessionPrincipal.ATTRIBUTE, principal(sessionId));
    }

    @Test
    void manifestReturns200WithRawJsonBytesWhenPresent() throws Exception {
        byte[] manifestBytes = "{\"schema\":1,\"arch\":\"aarch64\"}".getBytes();
        when(service.getManifest(eq(SESSION_ID), eq(ATTEMPT_ID), eq("aarch64")))
                .thenReturn(Optional.of(manifestBytes));

        mockMvc.perform(authedGet(BASE_URL + "/manifest", SESSION_ID)
                        .param("arch", "aarch64"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(content().bytes(manifestBytes));
    }

    @Test
    void manifestReturns404WhenAbsentOrArchUnknown() throws Exception {
        when(service.getManifest(eq(SESSION_ID), eq(ATTEMPT_ID), eq("invalid_arch")))
                .thenReturn(Optional.empty());

        mockMvc.perform(authedGet(BASE_URL + "/manifest", SESSION_ID)
                        .param("arch", "invalid_arch"))
                .andExpect(status().isNotFound());
    }

    @Test
    void manifestReturns404WhenSessionMismatch() throws Exception {
        mockMvc.perform(authedGet(BASE_URL + "/manifest", UUID.randomUUID())
                        .param("arch", "aarch64"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(service);
    }

    @Test
    void blobReturns200WithFullBytesAndAcceptRanges() throws Exception {
        byte[] blobBytes = new byte[]{1, 2, 3, 4, 5};
        when(service.getBlob(eq(SESSION_ID), eq(ATTEMPT_ID), eq(VALID_SHA)))
                .thenReturn(Optional.of(new StackLayerBlob(new ByteArrayResource(blobBytes), 5L)));

        mockMvc.perform(authedGet(BASE_URL + "/blob/" + VALID_SHA, SESSION_ID))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "5"))
                .andExpect(content().bytes(blobBytes));
    }

    @Test
    void blobReturns206WithContentRangeWhenValidRangeRequested() throws Exception {
        byte[] blobBytes = new byte[]{1, 2, 3, 4, 5};
        when(service.getBlob(eq(SESSION_ID), eq(ATTEMPT_ID), eq(VALID_SHA)))
                .thenReturn(Optional.of(new StackLayerBlob(new ByteArrayResource(blobBytes), 5L)));

        mockMvc.perform(authedGet(BASE_URL + "/blob/" + VALID_SHA, SESSION_ID)
                        .header(HttpHeaders.RANGE, "bytes=1-3"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 1-3/5"))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "3"))
                .andExpect(content().bytes(new byte[]{2, 3, 4}));
    }

    @Test
    void largeBlobReturnsResourcesWithoutReadingTheirStreams() throws Exception {
        long length = (long) Integer.MAX_VALUE + 100L;
        Resource resource = mock(Resource.class);
        when(resource.contentLength()).thenReturn(length);
        when(service.getBlob(SESSION_ID, ATTEMPT_ID, VALID_SHA))
                .thenReturn(Optional.of(new StackLayerBlob(resource, length)));
        StackLayerController controller = new StackLayerController(service);

        assertThat(controller.getBlob(SESSION_ID, VALID_SHA, null, principal(SESSION_ID)).getBody())
                .isSameAs(resource);
        Object body = controller.getBlob(SESSION_ID, VALID_SHA, "bytes=2147483648-2147483650",
                principal(SESSION_ID)).getBody();
        assertThat(body).isInstanceOf(ResourceRegion.class);
        assertThat(((ResourceRegion) body).getPosition()).isEqualTo(2147483648L);
        assertThat(((ResourceRegion) body).getCount()).isEqualTo(3L);
        verify(resource, never()).getInputStream();
    }

    @Test
    void blobReturns416WhenRangeIsUnsatisfiable() throws Exception {
        byte[] blobBytes = new byte[]{1, 2, 3, 4, 5};
        when(service.getBlob(eq(SESSION_ID), eq(ATTEMPT_ID), eq(VALID_SHA)))
                .thenReturn(Optional.of(new StackLayerBlob(new ByteArrayResource(blobBytes), 5L)));

        mockMvc.perform(authedGet(BASE_URL + "/blob/" + VALID_SHA, SESSION_ID)
                        .header(HttpHeaders.RANGE, "bytes=10-20"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */5"));
    }

    @Test
    void blobReturns400OnBadSha256Format() throws Exception {
        mockMvc.perform(authedGet(BASE_URL + "/blob/not-a-valid-sha", SESSION_ID))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void blobReturns404WhenShaNotFoundOrSessionMismatch() throws Exception {
        when(service.getBlob(eq(SESSION_ID), eq(ATTEMPT_ID), eq(VALID_SHA)))
                .thenReturn(Optional.empty());

        mockMvc.perform(authedGet(BASE_URL + "/blob/" + VALID_SHA, SESSION_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    void blobReturns404WhenSessionMismatch() throws Exception {
        mockMvc.perform(authedGet(BASE_URL + "/blob/" + VALID_SHA, UUID.randomUUID()))
                .andExpect(status().isNotFound());

        verifyNoInteractions(service);
    }

    @Test
    void manifestsReturns200WithOneBase64ManifestPerToolchain() throws Exception {
        byte[] maven = "{\"family\":\"maven\"}".getBytes();
        byte[] node = "{\"family\":\"node\"}".getBytes();
        when(service.getManifests(eq(SESSION_ID), eq(ATTEMPT_ID), eq("aarch64")))
                .thenReturn(Optional.of(List.of(new StackLayerEntry("maven", maven), new StackLayerEntry("node", node))));

        mockMvc.perform(authedGet(BASE_URL + "/manifests", SESSION_ID).param("arch", "aarch64"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.arch").value("aarch64"))
                .andExpect(jsonPath("$.layers[0].family").value("maven"))
                .andExpect(jsonPath("$.layers[0].manifest").value(Base64.getEncoder().encodeToString(maven)))
                .andExpect(jsonPath("$.layers[1].family").value("node"));
    }

    @Test
    void manifestsReturns503WhenAToolchainHasNoPublishedLayer() throws Exception {
        when(service.getManifests(eq(SESSION_ID), eq(ATTEMPT_ID), eq("x86_64")))
                .thenThrow(new StackLayerUnavailableException("node", "x86_64"));

        mockMvc.perform(authedGet(BASE_URL + "/manifests", SESSION_ID).param("arch", "x86_64"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void manifestsReturns404WhenThePathSessionIsNotTheCallers() throws Exception {
        mockMvc.perform(authedGet(BASE_URL + "/manifests", SESSION_ID)
                        .param("arch", "aarch64")
                        .requestAttr(SessionPrincipal.ATTRIBUTE, principal(UUID.randomUUID())))
                .andExpect(status().isNotFound());

        verifyNoInteractions(service);
    }
}
