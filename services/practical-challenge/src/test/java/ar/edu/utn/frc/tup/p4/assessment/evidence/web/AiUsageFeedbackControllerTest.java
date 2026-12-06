package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageFeedbackQueryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** El feedback de uso de IA del alumno: mismo 404 para abierto, ajeno e inexistente, y sin campos prohibidos. */
class AiUsageFeedbackControllerTest {

    private static final String URL = "/api/practical-challenge/attempts/attempt/ai-usage-feedback";

    private final AiUsageFeedbackQueryService service = mock(AiUsageFeedbackQueryService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AiUsageFeedbackController(service))
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge")
                .setControllerAdvice(new GlobalExceptionHandler(), new AiUsageFeedbackExceptionHandler()).build();
    }

    private static UsernamePasswordAuthenticationToken student(String id) {
        return new UsernamePasswordAuthenticationToken(id, null, List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }

    @Test
    void anOpenAttemptAnswers404WithPrivateNoStore() throws Exception {
        when(service.find("attempt", "owner", true)).thenReturn(Optional.empty());

        mvc.perform(get(URL).principal(student("owner"))).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "private, no-store"));
    }

    @Test
    void aForeignOrMissingAttemptAnswersTheSame404() throws Exception {
        when(service.find("attempt", "stranger", true)).thenThrow(new AttemptNotFoundException("attempt"));

        mvc.perform(get(URL).principal(student("stranger"))).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "private, no-store"));
    }

    @Test
    void aTeacherReadsWithoutTheOwnerRestriction() throws Exception {
        when(service.find("attempt", "teacher", false)).thenReturn(Optional.empty());

        mvc.perform(get(URL).principal(new UsernamePasswordAuthenticationToken("teacher", null,
                List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))))).andExpect(status().isNotFound());

        verify(service).find("attempt", "teacher", false);
    }

    @Test
    void theBodyHasOnlyTheFormativeFields() throws Exception {
        var intents = new AiUsageProfileResponse.Intents(1, 0, 0, 0, 0, 0);
        var body = new AiUsageFeedbackResponse("attempt", true, "aiu-v1",
                new AiUsageFeedbackResponse.Summary(1, 1, 0.5, 0.0, intents),
                List.of(new AiUsageFeedbackResponse.Item("ASKED_FOR_FULL_SOLUTION", "IMPROVE",
                        Map.of("count", 1, "total", 1))));
        when(service.find("attempt", "owner", true)).thenReturn(Optional.of(body));

        mvc.perform(get(URL).principal(student("owner"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value("attempt"))
                .andExpect(jsonPath("$.summary.own_code_ratio").value(0.5))
                .andExpect(jsonPath("$.feedback[0].code").value("ASKED_FOR_FULL_SOLUTION"))
                .andExpect(jsonPath("$.patterns").doesNotExist())
                .andExpect(jsonPath("$.feedback[0].turn_ids").doesNotExist())
                .andExpect(jsonPath("$.summary.final_code_ai_similarity").doesNotExist());
    }
}
