package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewPage;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.IntegrityContactService;
import ar.edu.utn.frc.tup.p4.services.IntegrityResolutionService;
import ar.edu.utn.frc.tup.p4.services.IntegrityReviewService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU112 + HU115-117 - The integrity endpoints check WHICH organization, not only WHO: an evaluation of the primary organization read,
 * contacted or resolved from another organization answers the same 404 as a missing one, even for an ADMIN, and
 * the services are never reached.
 */
@SpringBootTest
class IntegrityOrganizationIsolationTest {

    private static final String BASE = "/api/theoretical-challenge/corrections/integrity";
    private static final UUID EVALUATION = UUID.fromString("5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c99");
    private static final UUID FLAG = UUID.fromString("9e2d4f6a-1b3c-4d5e-8f7a-0b1c2d3e4f99");
    private static final String USER = "7c9e6679-7425-40de-944b-e07fc1f90ae7";
    private static final String CONTACT = "{\"message\":\"Necesitamos hablar sobre tu entrega\"}";
    private static final String RESOLVE = "{\"action\":\"DISMISS\"}";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private EvaluationRepository evaluations;

    @MockitoBean
    private IntegrityReviewService reviews;

    @MockitoBean
    private IntegrityContactService contacts;

    @MockitoBean
    private IntegrityResolutionService resolutions;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
        when(evaluations.findOrganizationIdById(EVALUATION)).thenReturn(Optional.of(TestOrganizations.PRIMARY));
    }

    @Test
    @DisplayName("HU115 - another organization's ADMIN reads a primary-organization review detail as 404")
    void anotherOrganizationCannotReadTheDetail() throws Exception {
        mockMvc.perform(as(get(BASE + "/{evaluationId}", EVALUATION), "ADMIN", TestOrganizations.OTHER_HEADER))
                .andExpect(status().isNotFound());
        verifyNoInteractions(reviews);
    }

    @Test
    @DisplayName("HU115 - the same organization still reads the detail")
    void theSameOrganizationReadsTheDetail() throws Exception {
        when(reviews.detail(TestOrganizations.PRIMARY, EVALUATION, USER, true)).thenReturn(new IntegrityReviewDetail(EVALUATION,
                UUID.randomUUID(), "Intento 1", Instant.parse("2026-10-21T12:00:00Z"), List.of(), null, null));
        mockMvc.perform(as(get(BASE + "/{evaluationId}", EVALUATION), "ADMIN", TestOrganizations.PRIMARY_HEADER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evaluation_id").value(EVALUATION.toString()));
    }

    @Test
    @DisplayName("HU115 - the review list is scoped to the caller's organization, ADMIN included")
    void theListIsScopedToTheCallerOrganization() throws Exception {
        when(reviews.list(any(), anyString(), anyBoolean(), any(), any(), anyString(), any()))
                .thenReturn(new IntegrityReviewPage(List.of(), 0, 20, 0));
        mockMvc.perform(as(get(BASE), "ADMIN", TestOrganizations.OTHER_HEADER)).andExpect(status().isOk());
        verify(reviews).list(eq(TestOrganizations.OTHER), eq(USER), eq(true), any(), any(), anyString(), any());
    }

    @Test
    @DisplayName("HU116 - another organization cannot contact a student about a primary-organization flag nor read its history")
    void anotherOrganizationCannotContact() throws Exception {
        mockMvc.perform(as(post(BASE + "/{evaluationId}/flags/{flagId}/contact", EVALUATION, FLAG), "PROFESSOR",
                        TestOrganizations.OTHER_HEADER).contentType(MediaType.APPLICATION_JSON).content(CONTACT))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(get(BASE + "/{evaluationId}/flags/{flagId}/contacts", EVALUATION, FLAG), "ADMIN",
                        TestOrganizations.OTHER_HEADER))
                .andExpect(status().isNotFound());
        verifyNoInteractions(contacts);
    }

    @Test
    @DisplayName("HU116 - the same organization still reads the contact history")
    void theSameOrganizationReadsTheHistory() throws Exception {
        when(contacts.history(eq(TestOrganizations.PRIMARY), eq(USER), eq(false), eq(EVALUATION), eq(FLAG))).thenReturn(List.of());
        mockMvc.perform(as(get(BASE + "/{evaluationId}/flags/{flagId}/contacts", EVALUATION, FLAG), "PROFESSOR",
                        TestOrganizations.PRIMARY_HEADER))
                .andExpect(status().isOk());
        verify(contacts).history(TestOrganizations.PRIMARY, USER, false, EVALUATION, FLAG);
    }

    @Test
    @DisplayName("HU117 - another organization's professor cannot resolve a primary-organization flag")
    void anotherOrganizationCannotResolve() throws Exception {
        mockMvc.perform(as(patch(BASE + "/{evaluationId}/flags/{flagId}", EVALUATION, FLAG), "PROFESSOR",
                        TestOrganizations.OTHER_HEADER).contentType(MediaType.APPLICATION_JSON).content(RESOLVE))
                .andExpect(status().isNotFound());
        verifyNoInteractions(resolutions);
    }

    @Test
    @DisplayName("HU117 - the same organization still resolves the flag")
    void theSameOrganizationResolves() throws Exception {
        when(resolutions.resolve(eq(TestOrganizations.PRIMARY), eq(EVALUATION), eq(FLAG), eq(USER), any()))
                .thenReturn(new IntegrityResolutionResponse(FLAG, IntegrityFlagStatus.DISMISSED, null, null,
                        List.of(FLAG)));
        mockMvc.perform(as(patch(BASE + "/{evaluationId}/flags/{flagId}", EVALUATION, FLAG), "PROFESSOR",
                        TestOrganizations.PRIMARY_HEADER).contentType(MediaType.APPLICATION_JSON).content(RESOLVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final String role,
                                                    final String organization) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, organization)
                .header(IdentityHeaders.USER_ID, USER)
                .header(IdentityHeaders.USER_ROLES, role);
    }
}
