package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengePreviewService;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Effective person-permission matrix for VPCR teacher authoring endpoints
 * with {@code AUTHZ_MODE=on}. Complements {@link ReviewChallengeHttpSecurityTest},
 * which runs in legacy/off mode and covers the role boundary and the missing
 * gateway identity (401) boundary.
 */
@WebMvcTest(ReviewChallengeController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class ReviewChallengePermissionHttpSecurityTest {
    private static final UUID TEACHER = UUID.fromString("50000000-0000-4000-8000-000000000004");
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String PATH = "/api/practical-challenge/challenges/challenge-1/review-content";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthzProperties properties;

    @Autowired
    private PermissionCache cache;

    @MockitoBean
    private PermissionSource permissions;

    @MockitoBean
    private ServiceTokenProvider serviceTokens;

    @MockitoBean
    private ReviewChallengeService service;

    @MockitoBean
    private ReviewChallengePreviewService previewService;

    @BeforeEach
    void enablesAuthorization() {
        properties.setMode(AuthzProperties.Mode.ON);
        cache.invalidateAll();
    }

    private static HttpHeaders identity(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, TEACHER.toString());
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());
        return headers;
    }

    private void grants(String... codes) {
        when(permissions.load(TEACHER))
                .thenReturn(new PermissionSnapshot(TEACHER, ORGANIZATION, 1, Set.of(codes)));
    }

    private ReviewChallengeAuthoringResponse response() {
        return new ReviewChallengeAuthoringResponse(
                "T", "S", null, null, List.of(), List.of(), null, 1, null,
                "DRAFT", null, null, List.of(), List.of(), List.of());
    }

    @Test
    void professorWithAuthoringWritePermissionCanSaveDraft() throws Exception {
        grants("practical-challenge.challenge-authoring.write");
        when(service.saveDraft(eq("challenge-1"), eq(TEACHER.toString()), any()))
                .thenReturn(response());

        mockMvc.perform(put(PATH).headers(identity("PROFESSOR"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Review\"}"))
                .andExpect(status().isOk());
        verify(service).saveDraft(eq("challenge-1"), eq(TEACHER.toString()), any());
    }

    @Test
    void professorWithoutEffectiveWritePermissionIsDenied() throws Exception {
        grants();

        mockMvc.perform(put(PATH).headers(identity("PROFESSOR"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Review\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service, previewService);
    }

    @Test
    void professorWithAuthoringReadPermissionCanReadAuthoring() throws Exception {
        grants("practical-challenge.challenge-authoring.read");
        when(service.findAuthoringByChallengeId("challenge-1", TEACHER.toString(), null))
                .thenReturn(Optional.of(response()));

        mockMvc.perform(get(PATH).headers(identity("PROFESSOR")))
                .andExpect(status().isOk());
        verify(service).findAuthoringByChallengeId("challenge-1", TEACHER.toString(), null);
    }

    @Test
    void professorWithoutEffectiveReadPermissionIsDenied() throws Exception {
        grants();

        mockMvc.perform(get(PATH).headers(identity("PROFESSOR")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service, previewService);
    }

    @Test
    void professorWithAuthoringWritePermissionCanMarkReady() throws Exception {
        grants("practical-challenge.challenge-authoring.write");
        when(service.markReady("challenge-1", TEACHER.toString(), "es")).thenReturn(response());

        mockMvc.perform(post(PATH + "/ready").headers(identity("PROFESSOR")))
                .andExpect(status().isOk());
        verify(service).markReady("challenge-1", TEACHER.toString(), "es");
    }

    @Test
    void studentIsDeniedOnAuthoringRoutes() throws Exception {
        grants();

        mockMvc.perform(put(PATH).headers(identity("STUDENT"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Review\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service, previewService);
    }

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecurity {
    }
}
