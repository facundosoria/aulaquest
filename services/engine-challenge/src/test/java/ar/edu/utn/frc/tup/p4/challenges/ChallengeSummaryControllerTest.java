package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeController;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * HTTP tests for the lightweight summary of a challenge: the teaching roles, the snake_case wire
 * names, and that it never needs the content service the full preview calls.
 */
@SpringBootTest(classes = {ChallengeWebFixture.class, ChallengeSummaryControllerTest.Slice.class})
@AutoConfigureMockMvc
@DisplayName("Challenge summary HTTP tests")
class ChallengeSummaryControllerTest {

    private static final String BASE = "/api/engine-challenge/challenges";
    private static final UUID PROFESSOR_ID = UUID.fromString("5a1d3d70-0000-4000-8000-000000000001");
    private static final UUID GESTOR_ID = UUID.fromString("5a1d3d70-0000-4000-8000-000000000002");
    private static final UUID ADMIN_ID = UUID.fromString("5a1d3d70-0000-4000-8000-000000000003");
    private static final UUID STUDENT_ID = UUID.fromString("5a1d3d70-0000-4000-8000-000000000004");
    private static final UUID CHALLENGE_ID = UUID.fromString("5a1d3d70-0000-4000-8000-000000000005");
    private static final String SUMMARY = BASE + "/" + CHALLENGE_ID + "/summary";

    @Autowired
    private MockMvc http;

    @MockitoBean
    private ChallengePreview preview;
    @MockitoBean
    private ChallengeLifecycle lifecycle;
    @MockitoBean
    private ChallengeEditing editing;
    @MockitoBean
    private ChallengeAttemptQueries attemptQueries;
    @MockitoBean
    private ChallengeReads reads;
    @MockitoBean
    private ChallengeAuthoringParameters authoringParameters;

    private static ChallengeSummaryResponse summary(ChallengeStatus status, Integer timeLimit) {
        return new ChallengeSummaryResponse(CHALLENGE_ID, "Búsqueda binaria", ChallengeType.PRACTICAL, status,
                ChallengeDifficulty.MEDIUM, 3, 2, timeLimit);
    }

    @Test
    @DisplayName("a professor reads the summary of a colleague's challenge with snake_case names")
    void professorReadsTheSummary() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.PUBLISHED, 45));

        http.perform(user(get(SUMMARY), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.title").value("Búsqueda binaria"))
                .andExpect(jsonPath("$.type").value("PRACTICAL"))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.difficulty").value("MEDIUM"))
                .andExpect(jsonPath("$.current_version").value(3))
                .andExpect(jsonPath("$.retries").value(2))
                .andExpect(jsonPath("$.time_limit_minutes").value(45))
                .andExpect(jsonPath("$.mandatory").doesNotExist())
                .andExpect(jsonPath("$.challengeId").doesNotExist())
                .andExpect(jsonPath("$.timeLimitMinutes").doesNotExist())
                .andExpect(jsonPath("$.currentVersion").doesNotExist());
    }

    @Test
    @DisplayName("a course manager reads the summary too")
    void courseManagerReadsTheSummary() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.PUBLISHED, null));

        http.perform(user(get(SUMMARY), GESTOR_ID, "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Búsqueda binaria"));
    }

    @Test
    @DisplayName("an admin reads the summary too")
    void adminReadsTheSummary() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.DRAFT, null));

        http.perform(user(get(SUMMARY), ADMIN_ID, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    @DisplayName("an archived challenge answers 200 with its status, so the editor can say so")
    void archivedChallengeAnswersItsStatus() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.ARCHIVED, null));

        http.perform(user(get(SUMMARY), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }

    @Test
    @DisplayName("a challenge without time limit answers a null time limit")
    void unlimitedChallengeAnswersNullTimeLimit() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.PUBLISHED, null));

        http.perform(user(get(SUMMARY), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.time_limit_minutes").value(nullValue()));
    }

    @Test
    @DisplayName("a student cannot read the summary")
    void studentIsForbidden() throws Exception {
        http.perform(user(get(SUMMARY), STUDENT_ID, "STUDENT"))
                .andExpect(status().isForbidden());

        verify(reads, never()).summary(any(), any());
    }

    @Test
    @DisplayName("a request without identity is not authenticated")
    void anonymousIsUnauthorized() throws Exception {
        http.perform(get(SUMMARY)).andExpect(status().isUnauthorized());

        verify(reads, never()).summary(any(), any());
    }

    @Test
    @DisplayName("an unknown challenge answers 404")
    void unknownChallengeIsNotFound() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        http.perform(user(get(SUMMARY), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("the summary never goes through the full preview, which calls the content service")
    void summaryDoesNotUseThePreview() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.PUBLISHED, null));

        http.perform(user(get(SUMMARY), PROFESSOR_ID, "PROFESSOR")).andExpect(status().isOk());

        verify(preview, never()).preview(any());
    }

    @Test
    @DisplayName("a malformed challenge id answers 400")
    void malformedIdIsBadRequest() throws Exception {
        http.perform(user(get(BASE + "/not-a-uuid/summary"), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("the caller's identity and organization reach the read, which scopes it")
    void passesTheCallerWithItsOrganization() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.PUBLISHED, 30));
        ArgumentCaptor<CurrentUser> caller = ArgumentCaptor.forClass(CurrentUser.class);

        http.perform(user(get(SUMMARY), PROFESSOR_ID, "PROFESSOR")).andExpect(status().isOk());

        verify(reads).summary(eq(CHALLENGE_ID), caller.capture());
        assertThat(caller.getValue().id()).isEqualTo(PROFESSOR_ID);
        assertThat(caller.getValue().organizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);
        assertThat(caller.getValue().admin()).isFalse();
    }

    @Test
    @DisplayName("an admin is passed as admin of its own organization, never of another one")
    void passesTheAdminFlag() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(summary(ChallengeStatus.PUBLISHED, null));
        ArgumentCaptor<CurrentUser> caller = ArgumentCaptor.forClass(CurrentUser.class);

        http.perform(user(get(SUMMARY), ADMIN_ID, "ADMIN")).andExpect(status().isOk());

        verify(reads).summary(eq(CHALLENGE_ID), caller.capture());
        assertThat(caller.getValue().admin()).isTrue();
        assertThat(caller.getValue().organizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("a challenge of another organization answers 404, like an unknown one")
    void anotherOrganizationIsNotFound() throws Exception {
        when(reads.summary(eq(CHALLENGE_ID), any(CurrentUser.class)))
                .thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        http.perform(user(get(SUMMARY), PROFESSOR_ID, "PROFESSOR", TestOrganizations.OTHER_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("a person without organization context answers 404 and nothing is read")
    void withoutOrganizationIsNotFound() throws Exception {
        http.perform(get(SUMMARY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound());

        verify(reads, never()).summary(any(), any());
    }

    @Test
    @DisplayName("a service principal cannot read the summary: it is a person route")
    void serviceIsRefused() throws Exception {
        http.perform(get(SUMMARY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "roadmap-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "challenges.catalog.read"))
                .andExpect(status().isForbidden());

        verify(reads, never()).summary(any(), any());
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID id, String role) {
        return user(request, id, role, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID id, String role,
            String organization) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, id)
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, organization);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ChallengeWebFixture.class, ChallengeController.class})
    static class Slice {
    }
}
