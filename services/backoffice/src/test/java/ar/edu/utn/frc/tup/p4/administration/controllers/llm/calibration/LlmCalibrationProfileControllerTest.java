package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationService;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc unit tests of {@link LlmCalibrationProfileController}: HTTP statuses and
 * the ErrorApi contract through the real {@link GlobalExceptionHandler}. Role
 * rules live in {@link LlmCalibrationProfileControllerSecurityTest}.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LlmCalibrationProfileController")
class LlmCalibrationProfileControllerTest {

    private static final String PROFILE_URL = "/api/backoffice/llm/golden-set/profile";

    @Mock
    private LlmCalibrationService calibrationService;

    @InjectMocks
    private LlmCalibrationProfileController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /golden-set/profile returns 200 with the profile exactly as T07 sent it")
    void getProfile_profileExists_returns200WithEveryField() throws Exception {
        // GIVEN
        when(calibrationService.getInstitutionalProfile()).thenReturn(Optional.of(Map.of(
                "goldenSetVersionId", "g-1",
                "extra", Map.of("kept", true))));

        // WHEN / THEN
        mockMvc.perform(get(PROFILE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goldenSetVersionId").value("g-1"))
                .andExpect(jsonPath("$.extra.kept").value(true));
    }

    @Test
    @DisplayName("GET /golden-set/profile returns 204 with an empty body when no profile is configured")
    void getProfile_noProfile_returns204WithEmptyBody() throws Exception {
        // GIVEN
        when(calibrationService.getInstitutionalProfile()).thenReturn(Optional.empty());

        // WHEN / THEN
        mockMvc.perform(get(PROFILE_URL))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    @DisplayName("GET /golden-set/profile answers 503 ErrorApi while T07 is unavailable")
    void getProfile_t07Unavailable_returns503WithErrorApi() throws Exception {
        // GIVEN
        when(calibrationService.getInstitutionalProfile())
                .thenThrow(new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE, "T07 is unavailable"));

        // WHEN / THEN
        mockMvc.perform(get(PROFILE_URL))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(HttpStatus.SERVICE_UNAVAILABLE.value()))
                .andExpect(jsonPath("$.message").value("T07 is unavailable"));
    }
}
