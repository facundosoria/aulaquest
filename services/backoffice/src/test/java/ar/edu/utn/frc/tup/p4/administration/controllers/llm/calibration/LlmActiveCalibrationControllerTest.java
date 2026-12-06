package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.ActiveModelCalibrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.CalibrationRunSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.CalibrationToleranceDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmActiveCalibrationService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl.DefaultLlmCalibrationClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl.LlmActiveCalibrationServiceImpl;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.Optional;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc unit tests of {@link LlmActiveCalibrationController}: the exact
 * snake_case body agreed with the front and the ErrorApi contract through the
 * real {@link GlobalExceptionHandler}. Role rules live in
 * {@link LlmActiveCalibrationControllerSecurityTest}.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LlmActiveCalibrationController")
class LlmActiveCalibrationControllerTest {

    private static final String URL = "/api/backoffice/llm/models/active/calibration";

    @Mock
    private LlmActiveCalibrationService activeCalibrationService;

    @Mock
    private GlobalParameterService parameterService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = mockMvcFor(activeCalibrationService);
    }

    @Test
    @DisplayName("GET returns 200 with exactly the agreed snake_case body")
    void getActiveModelCalibration_runExists_returns200WithTheExactBody() throws Exception {
        // GIVEN
        when(activeCalibrationService.getActiveModelCalibration()).thenReturn(calibration(
                CalibrationRunSummaryDto.builder()
                        .runId("9b1e2c3a-0000-4000-8000-000000000030")
                        .state("PASSED")
                        .maeFinal(new BigDecimal("3.25"))
                        .maxIndividualError(new BigDecimal("8"))
                        .finishedAt("2026-10-05T12:00:00Z")
                        .build()));

        // WHEN / THEN strict: no extra and no camelCase property
        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "model_id": "claude-sonnet",
                          "run": {
                            "run_id": "9b1e2c3a-0000-4000-8000-000000000030",
                            "state": "PASSED",
                            "mae_final": 3.25,
                            "max_individual_error": 8,
                            "finished_at": "2026-10-05T12:00:00Z"
                          },
                          "tolerance": {"average": 5, "dimension": 10}
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    @DisplayName("GET returns 200 with a null run when the active model never ran")
    void getActiveModelCalibration_neverCalibrated_returns200WithNullRun() throws Exception {
        // GIVEN
        when(activeCalibrationService.getActiveModelCalibration()).thenReturn(calibration(null));

        // WHEN / THEN the run property travels, as null
        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "model_id": "claude-sonnet",
                          "run": null,
                          "tolerance": {"average": 5, "dimension": 10}
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    @DisplayName("GET returns 200 with null measures for a technical failure")
    void getActiveModelCalibration_technicalFailure_returns200WithNullMeasures() throws Exception {
        // GIVEN
        when(activeCalibrationService.getActiveModelCalibration()).thenReturn(calibration(
                CalibrationRunSummaryDto.builder().runId("r-1").state("FAILED").build()));

        // WHEN / THEN
        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "model_id": "claude-sonnet",
                          "run": {
                            "run_id": "r-1",
                            "state": "FAILED",
                            "mae_final": null,
                            "max_individual_error": null,
                            "finished_at": null
                          },
                          "tolerance": {"average": 5, "dimension": 10}
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    @DisplayName("GET returns 204 without a body when T07 has no active model")
    void getActiveModelCalibration_noActiveModel_returns204WithoutBody() throws Exception {
        // GIVEN
        when(activeCalibrationService.getActiveModelCalibration()).thenReturn(Optional.empty());

        // WHEN / THEN
        mockMvc.perform(get(URL))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    @DisplayName("GET answers 404 ErrorApi when T07 itself answered 404")
    void getActiveModelCalibration_t07Answers404_returns404WithErrorApi() throws Exception {
        // GIVEN
        when(activeCalibrationService.getActiveModelCalibration())
                .thenThrow(new LlmCalibrationException(HttpStatus.NOT_FOUND, "Route not found"));

        // WHEN / THEN
        mockMvc.perform(get(URL))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(HttpStatus.NOT_FOUND.value()))
                .andExpect(jsonPath("$.error").value(HttpStatus.NOT_FOUND.getReasonPhrase()))
                .andExpect(jsonPath("$.message").value("Route not found"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("GET answers 503 ErrorApi while the T07 client is switched off")
    void getActiveModelCalibration_t07ClientDisabled_returns503WithErrorApi() throws Exception {
        // GIVEN the real use case over the fallback client of the default flag
        MockMvc disabled = mockMvcFor(
                new LlmActiveCalibrationServiceImpl(new DefaultLlmCalibrationClient(), parameterService));

        // WHEN / THEN
        disabled.perform(get(URL))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(HttpStatus.SERVICE_UNAVAILABLE.value()))
                .andExpect(jsonPath("$.error").value(HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase()))
                .andExpect(jsonPath("$.message").isNotEmpty());
        verifyNoInteractions(parameterService);
    }

    @ParameterizedTest(name = "service status {0}")
    @ValueSource(ints = {502, 503})
    @DisplayName("GET answers ErrorApi with the status the client raised")
    void getActiveModelCalibration_t07Fails_returnsItsStatusWithErrorApi(int status) throws Exception {
        // GIVEN
        HttpStatus raised = HttpStatus.valueOf(status);
        when(activeCalibrationService.getActiveModelCalibration())
                .thenThrow(new LlmCalibrationException(raised, "T07 said no"));

        // WHEN / THEN
        mockMvc.perform(get(URL))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.error").value(raised.getReasonPhrase()))
                .andExpect(jsonPath("$.message").value("T07 said no"));
    }

    private static MockMvc mockMvcFor(LlmActiveCalibrationService service) {
        return MockMvcBuilders.standaloneSetup(new LlmActiveCalibrationController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static Optional<ActiveModelCalibrationDto> calibration(CalibrationRunSummaryDto run) {
        return Optional.of(ActiveModelCalibrationDto.builder()
                .modelId("claude-sonnet")
                .run(run)
                .tolerance(CalibrationToleranceDto.builder()
                        .average(new BigDecimal("5")).dimension(new BigDecimal("10")).build())
                .build());
    }
}
