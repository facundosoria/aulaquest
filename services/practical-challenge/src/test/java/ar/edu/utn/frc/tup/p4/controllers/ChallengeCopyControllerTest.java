package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyResponse;
import ar.edu.utn.frc.tup.p4.exceptions.ChallengeCopyException;
import ar.edu.utn.frc.tup.p4.exceptions.ChallengeCopyExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCopyService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChallengeCopyControllerTest {

    private static final String BODY = "{\"source_challenge_id\":\"source\",\"destination_challenge_id\":"
            + "\"destination\",\"source_revision\":\"" + "a".repeat(40) + "\",\"target_professor_id\":\"professor\"}";

    private PracticalChallengeCopyService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(PracticalChallengeCopyService.class);
        mvc = MockMvcBuilders.standaloneSetup(new ChallengeCopyController(service))
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge")
                .setControllerAdvice(new ChallengeCopyExceptionHandler())
                .build();
    }

    @Test
    void answersCreatedWithTheNewRepository() throws Exception {
        when(service.copy(any())).thenReturn(new PracticalChallengeCopyService.CopyResult(
                new ChallengeCopyResponse("destination", "https://git.test/org/destination",
                        "https://git.test/org/source", "a".repeat(40)), true));

        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.challenge_id").value("destination"))
                .andExpect(jsonPath("$.repo_url").value("https://git.test/org/destination"))
                .andExpect(jsonPath("$.source_repo").value("https://git.test/org/source"))
                .andExpect(jsonPath("$.source_commit").value("a".repeat(40)));
    }

    @Test
    void answersOkOnAReplay() throws Exception {
        when(service.copy(any())).thenReturn(new PracticalChallengeCopyService.CopyResult(
                new ChallengeCopyResponse("destination", "https://git.test/org/destination",
                        "https://git.test/org/source", "a".repeat(40)), false));

        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    @Test
    void answersProblemJsonWithTheCopyCode() throws Exception {
        when(service.copy(any())).thenThrow(new ChallengeCopyException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CONFLICT, "already copied"));

        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_COPY_CONFLICT"))
                .andExpect(jsonPath("$.detail").value("already copied"));
    }

    @Test
    void rejectsABodyWithoutTheDestination() throws Exception {
        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source_challenge_id\":\"source\",\"source_revision\":\""
                                + "a".repeat(40) + "\",\"target_professor_id\":\"professor\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theBodyAndAnswerAreSnakeCase() throws Exception {
        when(service.copy(any())).thenReturn(new PracticalChallengeCopyService.CopyResult(
                new ChallengeCopyResponse("destination", "https://git.test/org/destination",
                        "https://git.test/org/source", "a".repeat(40)), true));

        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(jsonPath("$.repo_url").exists())
                .andExpect(jsonPath("$.source_commit").exists());
    }

    @Test
    void mapsAnInvalidRevisionToBadRequest() throws Exception {
        when(service.copy(any())).thenThrow(new ChallengeCopyException(HttpStatus.BAD_REQUEST,
                PracticalErrorCode.VALIDATION_ERROR, "source_revision must be a version number or a commit"));

        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void mapsAMissingSourceToNotFound() throws Exception {
        when(service.copy(any())).thenThrow(new ChallengeCopyException(HttpStatus.NOT_FOUND,
                PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_FOUND, "missing"));

        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_FOUND"));
    }

    @Test
    void mapsCleanupPendingToConflict() throws Exception {
        when(service.copy(any())).thenThrow(new ChallengeCopyException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CLEANUP_PENDING, "cleanup pending"));

        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_COPY_CLEANUP_PENDING"));
    }

    @Test
    void rejectsADestinationCohortThatIsNotAUuid() throws Exception {
        mvc.perform(post("/api/practical-challenge/internal/challenge-copies").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("\"target_professor_id\"",
                                "\"destination_course_cohort_id\":\"not-a-uuid\",\"target_professor_id\"")))
                .andExpect(status().isBadRequest());
    }
}
