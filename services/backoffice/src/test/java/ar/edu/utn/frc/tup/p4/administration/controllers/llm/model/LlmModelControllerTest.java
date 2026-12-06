package ar.edu.utn.frc.tup.p4.administration.controllers.llm.model;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmFunction;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelStatus;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmModelService;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc unit tests of {@link LlmModelController}: HTTP statuses, Bean Validation
 * limits of the deploy request and the ErrorApi contract through the real
 * {@link GlobalExceptionHandler}. Role rules live in {@link LlmModelControllerSecurityTest}.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LlmModelController")
class LlmModelControllerTest {

    private static final String MODELS_URL = "/api/backoffice/llm/models";

    private static final UUID MODEL_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private static final UUID CREDENTIAL_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock
    private LlmModelService modelService;

    @InjectMocks
    private LlmModelController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /models returns 200 with the page envelope")
    void listModels_serviceReturnsModels_returns200WithEnvelope() throws Exception {
        // GIVEN
        when(modelService.getModels(any(PageQueryDto.class))).thenReturn(
                PageDto.of(List.of(sampleModel(LlmModelStatus.APPROVED)), 0, 10));

        // WHEN / THEN
        mockMvc.perform(get(MODELS_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(MODEL_ID.toString()))
                .andExpect(jsonPath("$.content[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    @DisplayName("GET /models binds page and size into the query passed to the service")
    void listModels_pageAndSizeParams_bindsQuery() throws Exception {
        // GIVEN
        when(modelService.getModels(any(PageQueryDto.class))).thenReturn(PageDto.of(List.of(), 1, 5));
        ArgumentCaptor<PageQueryDto> captor = ArgumentCaptor.forClass(PageQueryDto.class);

        // WHEN
        mockMvc.perform(get(MODELS_URL).param("page", "1").param("size", "5"))
                .andExpect(status().isOk());

        // THEN
        verify(modelService).getModels(captor.capture());
        assertEquals(1, captor.getValue().resolvedPage());
        assertEquals(5, captor.getValue().resolvedSize(10));
    }

    @Test
    @DisplayName("GET /models accepts the boundary sizes 1 and 100")
    void listModels_boundarySizes_return200() throws Exception {
        // GIVEN
        when(modelService.getModels(any(PageQueryDto.class))).thenReturn(PageDto.of(List.of(), 0, 10));

        // WHEN / THEN
        mockMvc.perform(get(MODELS_URL).param("size", "1")).andExpect(status().isOk());
        mockMvc.perform(get(MODELS_URL).param("size", "100")).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0}={1} -> 400")
    @CsvSource({"size,101", "size,0", "size,-1", "size,abc", "page,-1", "page,abc", "page,1000001"})
    @DisplayName("GET /models rejects invalid paging with 400 problem+json and never calls the service")
    void listModels_invalidPaging_returns400ProblemJson(String name, String value) throws Exception {
        // GIVEN
        // WHEN / THEN
        mockMvc.perform(get(MODELS_URL).param(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(modelService);
    }

    @Test
    @DisplayName("GET /models/active returns 200 with the active model")
    void getActiveModel_modelIsActive_returns200WithModel() throws Exception {
        // GIVEN
        when(modelService.getActiveModel()).thenReturn(Optional.of(sampleModel(LlmModelStatus.ACTIVE)));

        // WHEN / THEN
        mockMvc.perform(get(MODELS_URL + "/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(MODEL_ID.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    @DisplayName("GET /models/active returns 204 with an empty body when no model is active")
    void getActiveModel_noActiveModel_returns204WithEmptyBody() throws Exception {
        // GIVEN
        when(modelService.getActiveModel()).thenReturn(Optional.empty());

        // WHEN / THEN
        mockMvc.perform(get(MODELS_URL + "/active"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    @DisplayName("POST /models returns 201 with the deployed model and no Location header")
    void deployModel_validRequest_returns201WithoutLocation() throws Exception {
        // GIVEN
        when(modelService.deployModel(any(DeployModelRequestDto.class)))
                .thenReturn(sampleModel(LlmModelStatus.PENDING_REVIEW));

        // WHEN / THEN
        mockMvc.perform(post(MODELS_URL).contentType(MediaType.APPLICATION_JSON).content(deployJson(Map.of())))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
    }

    @ParameterizedTest(name = "temperature = {0} is accepted")
    @CsvSource({"0.0", "2.0"})
    @DisplayName("POST /models accepts the inclusive limits of temperature")
    void deployModel_temperatureOnInclusiveLimit_returns201(String temperature) throws Exception {
        // GIVEN
        ArgumentCaptor<DeployModelRequestDto> captor = stubDeployAndCaptureRequest();

        // WHEN
        mockMvc.perform(post(MODELS_URL).contentType(MediaType.APPLICATION_JSON)
                        .content(deployJson(Map.of("temperature", temperature))))
                .andExpect(status().isCreated());

        // THEN
        verify(modelService).deployModel(captor.capture());
        assertEquals(0, new BigDecimal(temperature).compareTo(captor.getValue().getTemperature()));
    }

    @ParameterizedTest(name = "max_tokens = {0} is accepted")
    @CsvSource({"1", "100000"})
    @DisplayName("POST /models accepts the inclusive limits of max_tokens")
    void deployModel_maxTokensOnInclusiveLimit_returns201(int maxTokens) throws Exception {
        // GIVEN
        ArgumentCaptor<DeployModelRequestDto> captor = stubDeployAndCaptureRequest();

        // WHEN
        mockMvc.perform(post(MODELS_URL).contentType(MediaType.APPLICATION_JSON)
                        .content(deployJson(Map.of("max_tokens", String.valueOf(maxTokens)))))
                .andExpect(status().isCreated());

        // THEN
        verify(modelService).deployModel(captor.capture());
        assertEquals(maxTokens, captor.getValue().getMaxTokens());
    }

    @ParameterizedTest(name = "{0} = null is accepted")
    @CsvSource({"model_version", "temperature", "max_tokens"})
    @DisplayName("POST /models accepts a request without the fields T07 does not receive")
    void deployModel_optionalFieldNull_returns201(String field) throws Exception {
        // GIVEN
        ArgumentCaptor<DeployModelRequestDto> captor = stubDeployAndCaptureRequest();

        // WHEN
        mockMvc.perform(post(MODELS_URL).contentType(MediaType.APPLICATION_JSON)
                        .content(deployJson(Map.of(field, "null"))))
                .andExpect(status().isCreated());

        // THEN
        verify(modelService).deployModel(captor.capture());
        assertEquals("claude-sonnet", captor.getValue().getModelName());
    }

    @Test
    @DisplayName("POST /models accepts a request with only the credential, the model and the function")
    void deployModel_withoutOptionalFields_returns201() throws Exception {
        // GIVEN
        ArgumentCaptor<DeployModelRequestDto> captor = stubDeployAndCaptureRequest();
        String body = "{\"credential_id\":\"" + CREDENTIAL_ID + "\",\"model_name\":\"claude-sonnet\","
                + "\"function\":\"EVALUATOR\"}";

        // WHEN
        mockMvc.perform(post(MODELS_URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        // THEN
        verify(modelService).deployModel(captor.capture());
        assertNull(captor.getValue().getModelVersion());
        assertNull(captor.getValue().getTemperature());
        assertNull(captor.getValue().getMaxTokens());
    }

    @ParameterizedTest(name = "{0} = {1} -> {2}")
    @CsvSource(delimiter = '|', value = {
        "credential_id | null     | credential_id is required",
        "model_name    | null     | model_name cannot be blank",
        "model_name    | \"\"     | model_name cannot be blank",
        "model_name    | \"   \"  | model_name cannot be blank",
        "function     | null     | function is required",
        "temperature  | -0.01    | temperature must be between 0.0 and 2.0",
        "temperature  | 2.01     | temperature must be between 0.0 and 2.0",
        "max_tokens    | 0        | max_tokens must be between 1 and 100000",
        "max_tokens    | 100001   | max_tokens must be between 1 and 100000"
    })
    @DisplayName("POST /models rejects an invalid field with 400 ErrorApi and never calls the service")
    void deployModel_invalidField_returns400WithErrorApi(String field, String rawValue, String expectedMessage)
            throws Exception {
        // GIVEN
        String body = deployJson(Map.of(field, rawValue));

        // WHEN / THEN
        mockMvc.perform(post(MODELS_URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(HttpStatus.BAD_REQUEST.value()))
                .andExpect(jsonPath("$.error").value(HttpStatus.BAD_REQUEST.getReasonPhrase()))
                .andExpect(jsonPath("$.message").value(expectedMessage))
                .andExpect(jsonPath("$.timestamp").exists());
        verifyNoInteractions(modelService);
    }

    @Test
    @DisplayName("POST /models answers 503 ErrorApi when the LLM service client is not configured")
    void deployModel_clientNotConfigured_returns503WithErrorApi() throws Exception {
        // GIVEN
        String message = "The LLM service (T07) client is not configured; the operation was not applied";
        when(modelService.deployModel(any(DeployModelRequestDto.class)))
                .thenThrow(new LlmModelException(HttpStatus.SERVICE_UNAVAILABLE, message));

        // WHEN / THEN
        mockMvc.perform(post(MODELS_URL).contentType(MediaType.APPLICATION_JSON).content(deployJson(Map.of())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(HttpStatus.SERVICE_UNAVAILABLE.value()))
                .andExpect(jsonPath("$.message").value(message));
    }

    @Test
    @DisplayName("POST /models/{id}/activate returns 200 with the activated model")
    void activateModel_validId_returns200WithModel() throws Exception {
        // GIVEN
        when(modelService.activateModel(MODEL_ID)).thenReturn(sampleModel(LlmModelStatus.ACTIVE));

        // WHEN / THEN
        mockMvc.perform(post(MODELS_URL + "/{id}/activate", MODEL_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    @DisplayName("POST /models/{id}/activate keeps the upstream status and message in the ErrorApi")
    void activateModel_upstreamRejectsTransition_returns409WithErrorApi() throws Exception {
        // GIVEN
        String message = "Model " + MODEL_ID + " is not approved and cannot be activated";
        when(modelService.activateModel(MODEL_ID)).thenThrow(new LlmModelException(HttpStatus.CONFLICT, message));

        // WHEN / THEN
        mockMvc.perform(post(MODELS_URL + "/{id}/activate", MODEL_ID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(HttpStatus.CONFLICT.value()))
                .andExpect(jsonPath("$.message").value(message));
    }

    @Test
    @DisplayName("DELETE /models/{id} returns 204 and delegates the id")
    void deleteModel_validId_returns204() throws Exception {
        // GIVEN / WHEN
        mockMvc.perform(delete(MODELS_URL + "/{id}", MODEL_ID))
                .andExpect(status().isNoContent());

        // THEN
        verify(modelService).deleteModel(MODEL_ID);
    }

    @Test
    @DisplayName("DELETE /models/{id} returns 404 ErrorApi when the model does not exist")
    void deleteModel_unknownModel_returns404WithErrorApi() throws Exception {
        // GIVEN
        String message = "Model " + MODEL_ID + " does not exist";
        doThrow(new LlmModelException(HttpStatus.NOT_FOUND, message)).when(modelService).deleteModel(MODEL_ID);

        // WHEN / THEN
        mockMvc.perform(delete(MODELS_URL + "/{id}", MODEL_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(HttpStatus.NOT_FOUND.value()))
                .andExpect(jsonPath("$.message").value(message));
    }

    /**
     * Builds a valid deploy body as raw JSON, replacing the given fields with raw
     * JSON values (e.g. {@code null}, {@code "   "}, {@code 2.01}).
     */
    private String deployJson(Map<String, String> overrides) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("credential_id", "\"" + CREDENTIAL_ID + "\"");
        fields.put("model_name", "\"claude-sonnet\"");
        fields.put("model_version", "\"2026-06\"");
        fields.put("function", "\"EVALUATOR\"");
        fields.put("temperature", "0.20");
        fields.put("max_tokens", "800");
        fields.putAll(overrides);
        return fields.entrySet().stream()
                .map(entry -> "\"" + entry.getKey() + "\":" + entry.getValue())
                .collect(Collectors.joining(",", "{", "}"));
    }

    private ArgumentCaptor<DeployModelRequestDto> stubDeployAndCaptureRequest() {
        when(modelService.deployModel(any(DeployModelRequestDto.class)))
                .thenReturn(sampleModel(LlmModelStatus.PENDING_REVIEW));
        return ArgumentCaptor.forClass(DeployModelRequestDto.class);
    }

    private LlmModelDto sampleModel(LlmModelStatus status) {
        return LlmModelDto.builder()
                .id(MODEL_ID)
                .modelName("claude-sonnet")
                .modelVersion("2026-06")
                .function(LlmFunction.EVALUATOR)
                .status(status)
                .build();
    }
}
