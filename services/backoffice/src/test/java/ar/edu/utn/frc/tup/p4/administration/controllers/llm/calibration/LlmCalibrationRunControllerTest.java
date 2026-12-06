package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc unit tests of {@link LlmCalibrationRunController}: HTTP statuses, the
 * body relayed as T07 sent it and the ErrorApi contract through the real
 * {@link GlobalExceptionHandler}. Role rules live in
 * {@link LlmCalibrationRunControllerSecurityTest}.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LlmCalibrationRunController")
class LlmCalibrationRunControllerTest {

    private static final String RUNS_URL = "/api/backoffice/llm/golden-set/runs";

    private static final UUID RUN_ID = UUID.fromString("9b1e2c3a-0000-4000-8000-000000000030");

    private static final String RUN_URL = RUNS_URL + "/" + RUN_ID;

    @Mock
    private LlmCalibrationService calibrationService;

    @InjectMocks
    private LlmCalibrationRunController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /golden-set/runs returns 200 with the page envelope and the runs exactly as T07 sent them")
    void listRuns_runsExist_returns200WithEveryField() throws Exception {
        // GIVEN
        when(calibrationService.getRuns(any(PageQueryDto.class))).thenReturn(PageDto.of(List.of(
                Map.of("run_id", "r-2", "mae_final", 2.1, "extra", Map.of("kept", true)),
                Map.of("run_id", "r-1")), 0, 10));

        // WHEN / THEN the keys keep the name T07 gave them
        mockMvc.perform(get(RUNS_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].run_id").value("r-2"))
                .andExpect(jsonPath("$.content[0].mae_final").value(2.1))
                .andExpect(jsonPath("$.content[0].extra.kept").value(true))
                .andExpect(jsonPath("$.content[1].run_id").value("r-1"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    @DisplayName("GET /golden-set/runs returns 200 with an empty page when T07 has no runs")
    void listRuns_noRuns_returns200WithEmptyPage() throws Exception {
        // GIVEN
        when(calibrationService.getRuns(any(PageQueryDto.class))).thenReturn(PageDto.of(List.of(), 0, 10));

        // WHEN / THEN
        mockMvc.perform(get(RUNS_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.total_elements").value(0))
                .andExpect(jsonPath("$.total_pages").value(0));
    }

    @Test
    @DisplayName("GET /golden-set/runs binds page and size into the query passed to the service")
    void listRuns_pageAndSizeParams_bindsTheQuery() throws Exception {
        // GIVEN
        when(calibrationService.getRuns(any(PageQueryDto.class))).thenReturn(PageDto.of(List.of(), 2, 3));
        ArgumentCaptor<PageQueryDto> captor = ArgumentCaptor.forClass(PageQueryDto.class);

        // WHEN
        mockMvc.perform(get(RUNS_URL).param("page", "2").param("size", "3")).andExpect(status().isOk());

        // THEN
        verify(calibrationService).getRuns(captor.capture());
        assertEquals(2, captor.getValue().resolvedPage());
        assertEquals(3, captor.getValue().resolvedSize(10));
    }

    @ParameterizedTest(name = "{0}={1} -> 400")
    @CsvSource({"size,101", "size,0", "size,-1", "size,abc", "page,-1", "page,abc", "page,1000001"})
    @DisplayName("GET /golden-set/runs rejects invalid paging with 400 problem+json before calling the service")
    void listRuns_invalidPaging_returns400ProblemJson(String name, String value) throws Exception {
        // GIVEN / WHEN / THEN
        mockMvc.perform(get(RUNS_URL).param(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(calibrationService);
    }

    @Test
    @DisplayName("POST /golden-set/runs returns 202 with the answer of T07 and needs no body")
    void startRun_noBody_returns202WithTheAnswerOfT07() throws Exception {
        // GIVEN
        when(calibrationService.startRun(null)).thenReturn(Map.of("run_id", "r-1", "status", "QUEUED"));

        // WHEN / THEN
        mockMvc.perform(post(RUNS_URL))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.run_id").value("r-1"))
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }

    @Test
    @DisplayName("POST /golden-set/runs returns 202 with an empty object when T07 sent no body")
    void startRun_t07SentNoBody_returns202WithEmptyObject() throws Exception {
        // GIVEN
        when(calibrationService.startRun(null)).thenReturn(Map.of());

        // WHEN / THEN
        mockMvc.perform(post(RUNS_URL))
                .andExpect(status().isAccepted())
                .andExpect(content().json("{}"));
    }

    @Test
    @DisplayName("POST /golden-set/runs hands the Idempotency-Key of the request to the service")
    void startRun_idempotencyKeyHeader_isHandedOn() throws Exception {
        // GIVEN
        when(calibrationService.startRun("key-1")).thenReturn(Map.of("run_id", "r-1"));

        // WHEN
        mockMvc.perform(post(RUNS_URL).header("Idempotency-Key", "key-1"))
                .andExpect(status().isAccepted());

        // THEN
        verify(calibrationService).startRun("key-1");
    }

    @Test
    @DisplayName("POST /golden-set/runs ignores a body: the contract of T07 has none")
    void startRun_bodySent_isIgnored() throws Exception {
        // GIVEN
        when(calibrationService.startRun(null)).thenReturn(Map.of("run_id", "r-1"));

        // WHEN / THEN
        mockMvc.perform(post(RUNS_URL).contentType(MediaType.APPLICATION_JSON).content("{\"deploymentId\": \"d-1\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.run_id").value("r-1"));
    }

    @Test
    @DisplayName("GET /golden-set/runs/{runId} returns 200 with the run exactly as T07 sent it")
    void getRun_runExists_returns200WithEveryField() throws Exception {
        // GIVEN
        when(calibrationService.getRun(RUN_ID)).thenReturn(Map.of(
                "run_id", RUN_ID.toString(),
                "errors", List.of(Map.of("dimension", "correctness", "error", 4.3))));

        // WHEN / THEN
        mockMvc.perform(get(RUN_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run_id").value(RUN_ID.toString()))
                .andExpect(jsonPath("$.errors[0].dimension").value("correctness"))
                .andExpect(jsonPath("$.errors[0].error").value(4.3));
    }

    @Test
    @DisplayName("GET /golden-set/runs/{runId} answers 400 ErrorApi when the id is not a UUID")
    void getRun_idIsNotAUuid_returns400WithErrorApi() throws Exception {
        // GIVEN an id that is not a UUID

        // WHEN / THEN
        mockMvc.perform(get(RUNS_URL + "/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(HttpStatus.BAD_REQUEST.value()))
                .andExpect(jsonPath("$.error").value(HttpStatus.BAD_REQUEST.getReasonPhrase()))
                .andExpect(jsonPath("$.message").isNotEmpty());
        verifyNoInteractions(calibrationService);
    }

    @Test
    @DisplayName("GET /golden-set/runs/{runId} answers 404 ErrorApi when T07 does not know the run")
    void getRun_t07DoesNotKnowTheRun_returns404WithErrorApi() throws Exception {
        // GIVEN
        when(calibrationService.getRun(RUN_ID))
                .thenThrow(new LlmCalibrationException(HttpStatus.NOT_FOUND, "Run not found"));

        // WHEN / THEN
        mockMvc.perform(get(RUN_URL))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(HttpStatus.NOT_FOUND.value()))
                .andExpect(jsonPath("$.message").value("Run not found"));
    }

    @ParameterizedTest(name = "client status {0}")
    @ValueSource(ints = {400, 409, 502, 503})
    @DisplayName("POST /golden-set/runs answers ErrorApi with the status the client raised")
    void startRun_clientFails_returnsItsStatusWithErrorApi(int status) throws Exception {
        // GIVEN
        HttpStatus raised = HttpStatus.valueOf(status);
        when(calibrationService.startRun(null)).thenThrow(new LlmCalibrationException(raised, "T07 said no"));

        // WHEN / THEN
        mockMvc.perform(post(RUNS_URL))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.error").value(raised.getReasonPhrase()))
                .andExpect(jsonPath("$.message").value("T07 said no"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("GET /golden-set/runs answers 503 ErrorApi while T07 is unavailable")
    void listRuns_t07Unavailable_returns503WithErrorApi() throws Exception {
        // GIVEN
        when(calibrationService.getRuns(any(PageQueryDto.class)))
                .thenThrow(new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE, "T07 is unavailable"));

        // WHEN / THEN
        mockMvc.perform(get(RUNS_URL))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(HttpStatus.SERVICE_UNAVAILABLE.value()))
                .andExpect(jsonPath("$.message").value("T07 is unavailable"));
    }
}
