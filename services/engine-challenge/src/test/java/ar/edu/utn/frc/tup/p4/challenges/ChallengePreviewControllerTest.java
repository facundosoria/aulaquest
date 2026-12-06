package ar.edu.utn.frc.tup.p4.challenges;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeController;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * HTTP tests for the teaching preview of a challenge (#302): the PROFESSOR, GESTOR and
 * ADMIN role boundary, the snake_case wire names, and the deliberate absence of any
 * enrolment or ownership check.
 */
@SpringBootTest(classes = {ChallengeWebFixture.class, ChallengePreviewControllerTest.Slice.class})
@AutoConfigureMockMvc
@DisplayName("ChallengePreviewController HTTP Tests")
class ChallengePreviewControllerTest {

    private static final String BASE = "/api/engine-challenge/challenges";
    private static final UUID PROFESSOR_ID = UUID.fromString("0f9d3d70-0000-4000-8000-000000000001");
    private static final UUID GESTOR_ID = UUID.fromString("0f9d3d70-0000-4000-8000-000000000002");
    private static final UUID STUDENT_ID = UUID.fromString("0f9d3d70-0000-4000-8000-000000000003");
    private static final UUID CHALLENGE_ID = UUID.fromString("0f9d3d70-0000-4000-8000-000000000004");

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

    private ChallengePreviewResponse response() {
        ChallengePreviewResponse.TheoreticalContent content =
                new ChallengePreviewResponse.TheoreticalContent(UUID.randomUUID(), BigDecimal.TEN,
                        "IMMEDIATE", 100, "STANDARD", "CLASSIC", "FREE", "WALKWAY",
                        List.of(new ChallengePreviewResponse.TheoreticalContent.Question(
                                1, BigDecimal.TEN, "SINGLE_CHOICE", "Which one?", null)));
        return new ChallengePreviewResponse(CHALLENGE_ID, "Binary search", "Implement search",
                "THEORETICAL", "MEDIUM", "PUBLISHED", 3, "t04:content", null, 60, true, 2,
                new ChallengeSettingsBody(
                        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null),
                content);
    }

    @Test
    @DisplayName("a professor reads the full preview with snake_case names")
    void professorReadsThePreview() throws Exception {
        when(preview.preview(CHALLENGE_ID)).thenReturn(response());

        http.perform(user(get(BASE + "/" + CHALLENGE_ID + "/preview"), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.current_version").value(3))
                .andExpect(jsonPath("$.content_reference").value("t04:content"))
                .andExpect(jsonPath("$.theoretical_content.questions[0].statement").value("Which one?"))
                .andExpect(jsonPath("$.challengeId").doesNotExist())
                .andExpect(jsonPath("$.theoretical_content.contentId").doesNotExist());
    }

    @Test
    @DisplayName("a gestor reads the preview too")
    void gestorReadsThePreview() throws Exception {
        when(preview.preview(CHALLENGE_ID)).thenReturn(response());

        http.perform(user(get(BASE + "/" + CHALLENGE_ID + "/preview"), GESTOR_ID, "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Binary search"));
    }

    @Test
    @DisplayName("a student is refused: the preview is a teaching tool")
    void studentIsForbidden() throws Exception {
        http.perform(user(get(BASE + "/" + CHALLENGE_ID + "/preview"), STUDENT_ID, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("without identity the preview is unauthorized")
    void withoutIdentityIsUnauthorized() throws Exception {
        http.perform(get(BASE + "/" + CHALLENGE_ID + "/preview"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("an unknown challenge answers 404")
    void unknownChallengeIsNotFound() throws Exception {
        when(preview.preview(CHALLENGE_ID))
                .thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        http.perform(user(get(BASE + "/" + CHALLENGE_ID + "/preview"), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID id, String role) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, id)
                .header(IdentityHeaders.USER_ROLES, role);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ChallengeWebFixture.class, ChallengeController.class})
    static class Slice {
    }
}
