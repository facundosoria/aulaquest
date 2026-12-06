package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStudentResponse;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewContentStudentService;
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
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP authorization contract for the student-facing VPCR content endpoint. */
@WebMvcTest(ReviewContentStudentController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        AuthzConfiguration.class})
class ReviewContentStudentHttpSecurityTest {
    private static final String PATH = "/api/practical-challenge/attempts/attempt-1/review-challenge";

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
    private ReviewContentStudentService service;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void ownerReadsThePinnedStudentContent() throws Exception {
        when(service.findReadyContentForAttempt("attempt-1", "50000000-0000-4000-8000-000000000001"))
                .thenReturn(Optional.of(response()));

        mockMvc.perform(get(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Review"))
                .andExpect(jsonPath("$.diff.files").isArray());
        verify(service).findReadyContentForAttempt("attempt-1", "50000000-0000-4000-8000-000000000001");
    }

    @Test
    void unrelatedStudentGetsNotFound() throws Exception {
        when(service.findReadyContentForAttempt("attempt-1", "50000000-0000-4000-8000-000000000002"))
                .thenThrow(new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge content not found"));

        mockMvc.perform(get(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000002")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND"));
    }

    @Test
    void professorCannotUseTheStudentContentRoute() throws Exception {
        mockMvc.perform(get(PATH).headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000005")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void missingGatewayIdentityIsRejectedBeforeServiceInvocation() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    private ReviewContentStudentResponse response() {
        return new ReviewContentStudentResponse(UUID.randomUUID(), "Review", "Statement", "JAVA",
                null, List.of(), List.of("MAJOR"),
                new ReviewContentStudentResponse.Limits(50, 2000, 2000, 1000),
                new ReviewContentStudentResponse.DiffResponse(List.of()));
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
