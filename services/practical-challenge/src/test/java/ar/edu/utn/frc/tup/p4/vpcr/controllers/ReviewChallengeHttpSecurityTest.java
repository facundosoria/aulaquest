package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengePreviewService;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeService;
import org.junit.jupiter.api.Test;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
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

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP authorization matrix for VPCR teacher authoring endpoints. */
@WebMvcTest(ReviewChallengeController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        AuthzConfiguration.class})
class ReviewChallengeHttpSecurityTest {
    private static final String PATH = "/api/practical-challenge/challenges/challenge-1/review-content";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AuthzProperties authzProperties;

    @org.junit.jupiter.api.BeforeEach
    void legacyRoleMode() {
        authzProperties.setMode(AuthzProperties.Mode.OFF);
    }

    @MockitoBean
    private PermissionSource permissions;

    @MockitoBean
    private ServiceTokenProvider serviceTokens;


    @MockitoBean
    private ReviewChallengeService service;

    @MockitoBean
    private ReviewChallengePreviewService previewService;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void professorCanReadAuthoringContent() throws Exception {
        when(service.findAuthoringByChallengeId("challenge-1", "50000000-0000-4000-8000-000000000004", null))
                .thenReturn(Optional.of(new ReviewChallengeAuthoringResponse(
                        "T", "S", null, null, List.of(), List.of(), null, 1, null,
                        "DRAFT", null, null, List.of(), List.of(), List.of())));

        mockMvc.perform(get(PATH).headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000004")))
                .andExpect(status().isOk());
        verify(service).findAuthoringByChallengeId("challenge-1", "50000000-0000-4000-8000-000000000004", null);
    }

    @Test
    void professorOutsideChallengeCourseCannotReadContentStatus() throws Exception {
        when(service.contentStatus("challenge-1", "50000000-0000-4000-8000-000000000005"))
                .thenThrow(new ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException());

        mockMvc.perform(get(PATH + "/status")
                        .headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000005")))
                .andExpect(status().isForbidden());

        verify(service).contentStatus("challenge-1", "50000000-0000-4000-8000-000000000005");
    }

    @Test
    void professorPreviewReturnsWarningsAsStringsInTheWireResponse() throws Exception {
        when(previewService.previewAuthoring(
                org.mockito.ArgumentMatchers.eq("challenge-1"),
                org.mockito.ArgumentMatchers.eq("50000000-0000-4000-8000-000000000004"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(new ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengePreviewResponse(
                        List.of(), List.of("file has no changes"), null));

        mockMvc.perform(post(PATH + "/preview").headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000004"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"T","statement":"S","files":[]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files").isArray())
                .andExpect(jsonPath("$.warnings").isArray())
                .andExpect(jsonPath("$.warnings[0]").value("file has no changes"));

        verify(previewService).previewAuthoring(
                org.mockito.ArgumentMatchers.eq("challenge-1"),
                org.mockito.ArgumentMatchers.eq("50000000-0000-4000-8000-000000000004"),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void professorCanSaveTheDraft() throws Exception {
        when(service.saveDraft(org.mockito.ArgumentMatchers.eq("challenge-1"),
                org.mockito.ArgumentMatchers.eq("50000000-0000-4000-8000-000000000004"), org.mockito.ArgumentMatchers.any()))
                .thenReturn(response());

        mockMvc.perform(put(PATH).headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000004"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Review\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void professorCanMarkTheDraftReady() throws Exception {
        when(service.markReady("challenge-1", "50000000-0000-4000-8000-000000000004", "es"))
                .thenReturn(response());

        mockMvc.perform(post(PATH + "/ready").headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000004")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void studentCannotUseAuthoringRoutes() throws Exception {
        mockMvc.perform(put(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Review\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service, previewService);
    }

    @Test
    void missingGatewayIdentityCannotWriteAuthoringContent() throws Exception {
        mockMvc.perform(put(PATH)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Review\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service, previewService);
    }

    @Test
    void staleLockVersionReturnsConflict() throws Exception {
        when(service.saveDraft(org.mockito.ArgumentMatchers.eq("challenge-1"),
                org.mockito.ArgumentMatchers.eq("50000000-0000-4000-8000-000000000004"), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new VpcrValidationException(PracticalErrorCode.CONFLICT,
                        "The VPCR draft was modified after it was read"));

        mockMvc.perform(put(PATH).headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000004"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Review\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void missingGatewayIdentityCannotReadAuthoringContent() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service, previewService);
    }

    private ReviewChallengeAuthoringResponse response() {
        return new ReviewChallengeAuthoringResponse(
                "T", "S", null, null, List.of(), List.of(), null, 1, null,
                "DRAFT", null, null, List.of(), List.of(), List.of());
    }

    private HttpHeaders identity(String role, String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
