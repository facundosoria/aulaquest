package ar.edu.utn.frc.tup.p4.challenges;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PracticalAuthoringContextResponse;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Verifies who may read the practical authoring context and that the caller organization is required. */
@SpringBootTest
@AutoConfigureMockMvc
class PracticalAuthoringControllerTest {

    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID COURSE_COHORT_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private ChallengeReads reads;

    @Test
    @DisplayName("practical-challenge-service reads the authoring context of its organization with course_cohort_id")
    void practicalServiceReadsContextOfItsOrganization() throws Exception {
        when(reads.practicalAuthoring(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(
                new PracticalAuthoringContextResponse(CHALLENGE_ID, AUTHOR_ID, "PRACTICAL", "PUBLISHED",
                        "Workspace task", "ADVANCED", 4, COURSE_COHORT_ID.toString(), null));

        mockMvc.perform(practicalService(get(authoringUrl())
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.course_cohort_id").value(COURSE_COHORT_ID.toString()));
    }

    @Test
    @DisplayName("The authoring context carries ide_tutorial only for the tutorial, and omits it otherwise")
    void authoringContextCarriesTheTutorialMarkOnlyWhenTrue() throws Exception {
        when(reads.practicalAuthoring(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(
                new PracticalAuthoringContextResponse(CHALLENGE_ID, AUTHOR_ID, "PRACTICAL", "PUBLISHED",
                        "Tutorial", "BASIC", 1, COURSE_COHORT_ID.toString(), Boolean.TRUE));

        mockMvc.perform(practicalService(get(authoringUrl())
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ide_tutorial").value(true));

        when(reads.practicalAuthoring(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(
                new PracticalAuthoringContextResponse(CHALLENGE_ID, AUTHOR_ID, "PRACTICAL", "PUBLISHED",
                        "Normal", "BASIC", 1, COURSE_COHORT_ID.toString(), null));

        mockMvc.perform(practicalService(get(authoringUrl())
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ide_tutorial").doesNotExist());
    }

    @Test
    @DisplayName("A challenge of another organization answers 404, like an unknown identity")
    void otherOrganizationAnswersNotFound() throws Exception {
        when(reads.practicalAuthoring(CHALLENGE_ID, TestOrganizations.OTHER))
                .thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        mockMvc.perform(practicalService(get(authoringUrl())
                        .param("organization_id", TestOrganizations.OTHER_ID))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.OTHER_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("A service without organization context is forbidden and never reaches the service")
    void missingOrganizationIsForbidden() throws Exception {
        mockMvc.perform(practicalService(get(authoringUrl())))
                .andExpect(status().isForbidden());

        verify(reads, never()).practicalAuthoring(any(), any());
    }

    @Test
    @DisplayName("A different MS service identity is forbidden even with a valid organization")
    void otherServiceIdentityIsForbidden() throws Exception {
        mockMvc.perform(get(authoringUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());

        verify(reads, never()).practicalAuthoring(eq(CHALLENGE_ID), any());
    }

    private String authoringUrl() {
        return privatePath + "/challenges/" + CHALLENGE_ID + "/practical-authoring-context";
    }

    private static MockHttpServletRequestBuilder practicalService(MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                .header(IdentityHeaders.SERVICE_SCOPES, "MS,challenges.catalog.read");
    }
}
