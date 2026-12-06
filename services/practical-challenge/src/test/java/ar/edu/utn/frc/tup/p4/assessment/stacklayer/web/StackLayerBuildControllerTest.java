package ar.edu.utn.frc.tup.p4.assessment.stacklayer.web;

import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.ChallengeStackLayerBuildService;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerBuildJob;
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
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = StackLayerBuildController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class})
class StackLayerBuildControllerTest {

    private static final String BASE_URL = "/api/practical-challenge/stack-layer-builds";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChallengeStackLayerBuildService builds;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private MockHttpServletRequestBuilder asService(MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                .header(IdentityHeaders.SERVICE_ID, "stack-layer-builder")
                .header(IdentityHeaders.SERVICE_SCOPES, "MS");
    }

    @Test
    void claimHandsTheBuildToAService() throws Exception {
        when(builds.claim()).thenReturn(Optional.of(new StackLayerBuildJob("ch-1", "https://git.example/t.git",
                "a".repeat(40), List.of("maven"), List.of(new ar.edu.utn.frc.tup.p4.assessment.session.domain.Toolchain(
                        "maven", "registry.example/maven@sha256:" + "a".repeat(64))),
                "token-1", Instant.parse("2026-10-27T12:45:00Z"))));

        mockMvc.perform(asService(post(BASE_URL + "/claim")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aliases[0]").value("maven"))
                .andExpect(jsonPath("$.toolchains[0].alias").value("maven"))
                .andExpect(jsonPath("$.toolchains[0].image").value("registry.example/maven@sha256:" + "a".repeat(64)));
    }

    @Test
    void claimAnswers204WhenNothingNeedsABuild() throws Exception {
        when(builds.claim()).thenReturn(Optional.empty());

        mockMvc.perform(asService(post(BASE_URL + "/claim"))).andExpect(status().isNoContent());
    }

    @Test
    void completeAnswers409WhenTheClaimIsNoLongerHeld() throws Exception {
        when(builds.complete(eq("ch-1"), eq("token-1"), any(), any())).thenReturn(false);

        mockMvc.perform(asService(post(BASE_URL + "/ch-1/complete"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claim_token\":\"token-1\",\"commit_sha\":\"abc\",\"arches\":[\"aarch64\"]}"))
                .andExpect(status().isConflict());
    }

    @Test
    void refusesACallerThatIsNotAService() throws Exception {
        mockMvc.perform(post(BASE_URL + "/claim")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "student-1")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(builds);
    }

    @Test
    void uploadRequiresTheLiveClaimToken() throws Exception {
        when(builds.hasValidClaim("ch-1", null)).thenReturn(false);
        mockMvc.perform(asService(put(BASE_URL + "/ch-1/blobs/" + "a".repeat(64)))
                        .contentType("application/octet-stream").header("Content-Length", "1").content("x"))
                .andExpect(status().isForbidden());
    }

    @Test
    void blobUploadMapsDigestMismatchAndOversizeToContractStatuses() throws Exception {
        String sha = "a".repeat(64);
        when(builds.hasValidClaim("ch-1", "claim-1")).thenReturn(true);
        doThrow(new ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerVolume.DigestMismatchException())
                .when(builds).putBlob(eq(sha), eq(1L), any());
        mockMvc.perform(asService(put(BASE_URL + "/ch-1/blobs/" + sha).header("X-Claim-Token", "claim-1")
                        .contentType("application/octet-stream").content("x")))
                .andExpect(status().isUnprocessableEntity());
        verify(builds).putBlob(eq(sha), eq(1L), any());
    }

    @Test
    void manifestUploadRejectsBodiesAboveTheLimit() throws Exception {
        when(builds.hasValidClaim("ch-1", "claim-1")).thenReturn(true);
        mockMvc.perform(asService(put(BASE_URL + "/ch-1/manifests/node/aarch64")
                        .header("X-Claim-Token", "claim-1").contentType(MediaType.APPLICATION_JSON)
                        .content(new byte[1048577])))
                .andExpect(status().isPayloadTooLarge());
    }
}
