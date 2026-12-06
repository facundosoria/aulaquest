package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterCatalogQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit tests for the HTTP mapping, headers and validation of ParameterController.
 * Authorization by role is covered in ParameterControllerSecurityTest.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
public class ParameterControllerTest {

    /**
     * Base path of the parameters endpoints.
     */
    private static final String BASE_URL = "/api/administration/parameters";

    /**
     * Idempotency header name.
     */
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    /**
     * Actor header name, injected by the gateway.
     */
    private static final String USER_ID_HEADER = "X-User-Id";

    /**
     * A valid reason for the change.
     */
    private static final String VALID_REASON = "Adjustment agreed in department meeting";

    /**
     * Mocked use case port.
     */
    @Mock
    private GlobalParameterService parameterService;

    /**
     * Controller under test, built with the mocked port.
     */
    @InjectMocks
    private ParameterController controller;

    /**
     * MockMvc over the controller alone.
     */
    private MockMvc mockMvc;

    /**
     * Builds a standalone MockMvc with GlobalExceptionHandler before each test.
     */
    @BeforeEach
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    /**
     * Helper to build a request body.
     */
    private String body(String valueJson, String reason) {
        return "{\"value\":" + valueJson + ",\"reason\":\"" + reason + "\"}";
    }

    /**
     * Without page and size the catalog keeps the bare array every consumer reads today.
     */
    @Test
    @DisplayName("findAll without page and size returns the whole catalog as a bare array")
    void findAll_noPagingParams_returnsBareArrayAndNeverThePage() throws Exception {
        // GIVEN
        when(parameterService.findAll()).thenReturn(List.of(
                ParameterResponseDto.builder().key("PAR-01").value(1).version(1).build(),
                ParameterResponseDto.builder().key("PAR-13").value(3).version(2).build()));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].key").value("PAR-13"))
                .andExpect(jsonPath("$[1].updated_by").doesNotExist())
                .andExpect(jsonPath("$.content").doesNotExist());
        verify(parameterService, never()).findAll(any(ParameterCatalogQueryDto.class));
    }

    /**
     * Sending only one of the paging parameters is enough to get the envelope.
     */
    @ParameterizedTest(name = "{0}={1}")
    @CsvSource({"page,0", "size,100"})
    @DisplayName("findAll with only page or only size returns the paginated envelope")
    void findAll_singlePagingParam_returnsEnvelope(String name, String value) throws Exception {
        // GIVEN
        when(parameterService.findAll(any(ParameterCatalogQueryDto.class))).thenReturn(PageDto.of(List.of(
                ParameterResponseDto.builder().key("PAR-13").value(3).version(2).build()), 0, 100));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).param(name, value))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].key").value("PAR-13"))
                .andExpect(jsonPath("$.total_elements").value(1));
        verify(parameterService, never()).findAll();
    }

    /**
     * GET catalog page returns key, value and version, and never who changed it.
     */
    @Test
    @DisplayName("findAll with page returns 200 with key, value and version and no author")
    public void findAll_existingCatalog_returns200WithoutAuthorOrHistory() throws Exception {
        // GIVEN
        when(parameterService.findAll(any(ParameterCatalogQueryDto.class))).thenReturn(PageDto.of(List.of(
                ParameterResponseDto.builder().key("PAR-13").value(3).version(2).build()), 0, 100));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].key").value("PAR-13"))
                .andExpect(jsonPath("$.content[0].value").value(3))
                .andExpect(jsonPath("$.content[0].version").value(2))
                .andExpect(jsonPath("$.content[0].updated_by").doesNotExist())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    /**
     * The page and size query parameters reach the service as received.
     */
    @Test
    @DisplayName("findAll binds page and size from the query string and passes them to the service")
    void findAll_pageAndSizeParams_arePassedToTheService() throws Exception {
        // GIVEN
        ArgumentCaptor<ParameterCatalogQueryDto> captor = ArgumentCaptor.forClass(ParameterCatalogQueryDto.class);
        when(parameterService.findAll(any(ParameterCatalogQueryDto.class))).thenReturn(PageDto.of(List.of(), 2, 10));

        // WHEN
        mockMvc.perform(get(BASE_URL).param("page", "2").param("size", "10"))
                .andExpect(status().isOk());

        // THEN
        verify(parameterService).findAll(captor.capture());
        assertEquals(2, captor.getValue().resolvedPage());
        assertEquals(10, captor.getValue().resolvedSize(100));
    }

    /**
     * The catalog filters and the order reach the service as received.
     */
    @Test
    @DisplayName("findAll binds type, status, q and sort from the query string and passes them to the service")
    void findAll_filterParams_arePassedToTheService() throws Exception {
        // GIVEN
        ArgumentCaptor<ParameterCatalogQueryDto> captor = ArgumentCaptor.forClass(ParameterCatalogQueryDto.class);
        when(parameterService.findAll(any(ParameterCatalogQueryDto.class))).thenReturn(PageDto.of(List.of(), 0, 10));

        // WHEN
        mockMvc.perform(get(BASE_URL).param("page", "0").param("size", "10").param("type", "COURSE")
                        .param("status", "ACTIVE").param("q", "vidas").param("sort", "name,desc"))
                .andExpect(status().isOk());

        // THEN
        verify(parameterService).findAll(captor.capture());
        assertEquals("COURSE", captor.getValue().getType());
        assertEquals("ACTIVE", captor.getValue().getStatus());
        assertEquals("vidas", captor.getValue().getQ());
        assertEquals("name,desc", captor.getValue().getSort());
    }

    /**
     * A filter or an order outside the contract is a 400 problem+json and never reaches the service.
     */
    @ParameterizedTest(name = "{0}={1} -> 400")
    @CsvSource({"type,PLATFORM", "status,DEPRECATED", "sort,value", "sort,'name,up'", "sort,key;desc"})
    @DisplayName("findAll rejects an unknown type, status or sort with 400 problem+json")
    void findAll_invalidFilter_returns400ProblemJson(String name, String value) throws Exception {
        // GIVEN
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).param("page", "0").param(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(parameterService);
    }

    /**
     * The search has a length limit, so a huge q cannot be scanned against the catalog.
     */
    @Test
    @DisplayName("findAll rejects a q longer than 200 characters with 400 problem+json")
    void findAll_searchOverLimit_returns400ProblemJson() throws Exception {
        // GIVEN
        String longSearch = "a".repeat(ParameterCatalogQueryDto.MAX_SEARCH_LENGTH + 1);

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).param("page", "0").param("q", longSearch))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(parameterService);
    }

    /**
     * Both inclusive limits of size are valid.
     */
    @Test
    @DisplayName("findAll accepts the inclusive limits of size")
    void findAll_sizeOnInclusiveLimits_returns200() throws Exception {
        // GIVEN
        when(parameterService.findAll(any(ParameterCatalogQueryDto.class))).thenReturn(PageDto.of(List.of(), 0, 100));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).param("size", "1")).andExpect(status().isOk());
        mockMvc.perform(get(BASE_URL).param("size", "100")).andExpect(status().isOk());
    }

    /**
     * Invalid paging is a 400 problem+json and never a 500 nor a bare array.
     */
    @ParameterizedTest(name = "{0}={1} -> 400")
    @CsvSource({"size,101", "size,0", "size,-1", "size,abc", "page,-1", "page,abc", "page,1000001"})
    @DisplayName("findAll rejects invalid paging with 400 problem+json and never calls the service")
    void findAll_invalidPaging_returns400ProblemJson(String name, String value) throws Exception {
        // GIVEN
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).param(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(parameterService);
    }

    /**
     * GET by key returns the current value.
     */
    @Test
    @DisplayName("findByKey returns 200 with the current value when the parameter exists")
    public void findByKey_existingParameter_returns200WithCurrentValue() throws Exception {
        // GIVEN
        when(parameterService.findByKey("PAR-13"))
                .thenReturn(ParameterResponseDto.builder().key("PAR-13").value(3).version(2).build());

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/PAR-13"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("PAR-13"))
                .andExpect(jsonPath("$.value").value(3))
                .andExpect(jsonPath("$.version").value(2));
    }

    /**
     * PUT with a valid change returns the resulting value and version (CA1) and forwards the actor.
     */
    @Test
    @DisplayName("update returns 200 with resulting value and version and forwards key, actor and idempotency key")
    public void update_validChange_returns200AndDelegatesWithActorAndIdempotencyKey() throws Exception {
        // GIVEN
        when(parameterService.update(anyString(), any(UpdateParameterRequestDto.class), anyString(), anyString()))
                .thenReturn(ParameterResponseDto.builder().key("PAR-13").value(4).version(3).build());

        // WHEN
        mockMvc.perform(put(BASE_URL + "/PAR-13")
                        .header(IDEMPOTENCY_HEADER, "idem-1")
                        .header(USER_ID_HEADER, "usr-admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("4", VALID_REASON)))
                // THEN
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("PAR-13"))
                .andExpect(jsonPath("$.value").value(4))
                .andExpect(jsonPath("$.version").value(3));

        ArgumentCaptor<UpdateParameterRequestDto> requestCaptor =
                ArgumentCaptor.forClass(UpdateParameterRequestDto.class);
        verify(parameterService).update(eq("PAR-13"), requestCaptor.capture(), eq("idem-1"), eq("usr-admin-1"));
        assertEquals(4, requestCaptor.getValue().getValue());
        assertEquals(VALID_REASON, requestCaptor.getValue().getReason());
    }

    /**
     * PUT without Idempotency-Key is rejected.
     */
    @Test
    @DisplayName("update returns 400 and does not call the service when the Idempotency-Key header is missing")
    public void update_missingIdempotencyKey_returns400WithoutCallingService() throws Exception {
        // GIVEN / WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/PAR-13")
                        .header(USER_ID_HEADER, "usr-admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("4", VALID_REASON)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(parameterService);
    }

    /**
     * PUT with an empty reason is accepted: the reason is optional.
     */
    @Test
    @DisplayName("update returns 200 and delegates when the reason is blank")
    public void update_blankReason_returns200AndDelegates() throws Exception {
        // GIVEN
        when(parameterService.update(anyString(), any(UpdateParameterRequestDto.class), anyString(), anyString()))
                .thenReturn(ParameterResponseDto.builder().key("PAR-13").value(4).version(3).build());

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/PAR-13")
                        .header(IDEMPOTENCY_HEADER, "idem-1")
                        .header(USER_ID_HEADER, "usr-admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("4", "   ")))
                .andExpect(status().isOk());

        verify(parameterService).update(eq("PAR-13"), any(UpdateParameterRequestDto.class), eq("idem-1"),
                eq("usr-admin-1"));
    }

    /**
     * PUT without the reason field at all is accepted: the reason is optional.
     */
    @Test
    @DisplayName("update returns 200 and delegates with a null reason when the reason is omitted")
    public void update_missingReason_returns200AndDelegates() throws Exception {
        // GIVEN
        when(parameterService.update(anyString(), any(UpdateParameterRequestDto.class), anyString(), anyString()))
                .thenReturn(ParameterResponseDto.builder().key("PAR-13").value(4).version(3).build());

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/PAR-13")
                        .header(IDEMPOTENCY_HEADER, "idem-1")
                        .header(USER_ID_HEADER, "usr-admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":4}"))
                .andExpect(status().isOk());

        verify(parameterService).update(eq("PAR-13"), any(UpdateParameterRequestDto.class), eq("idem-1"),
                eq("usr-admin-1"));
    }

    /**
     * PUT with a short reason is accepted: there is no minimum length.
     */
    @Test
    @DisplayName("update returns 200 when the reason is short")
    public void update_shortReason_returns200() throws Exception {
        // GIVEN
        when(parameterService.update(anyString(), any(UpdateParameterRequestDto.class), anyString(), anyString()))
                .thenReturn(ParameterResponseDto.builder().key("PAR-13").value(4).version(3).build());

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/PAR-13")
                        .header(IDEMPOTENCY_HEADER, "idem-1")
                        .header(USER_ID_HEADER, "usr-admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("4", "ok")))
                .andExpect(status().isOk());
    }

    /**
     * PUT with a reason above the maximum length is rejected.
     */
    @Test
    @DisplayName("update returns 400 and does not call the service when the reason is too long")
    public void update_reasonTooLong_returns400WithoutCallingService() throws Exception {
        // GIVEN
        String longReason = "a".repeat(UpdateParameterRequestDto.REASON_MAX_LENGTH + 1);

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/PAR-13")
                        .header(IDEMPOTENCY_HEADER, "idem-1")
                        .header(USER_ID_HEADER, "usr-admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("4", longReason)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(parameterService);
    }

    /**
     * PUT without a value is rejected.
     */
    @Test
    @DisplayName("update returns 400 and does not call the service when the value is missing")
    public void update_missingValue_returns400WithoutCallingService() throws Exception {
        // GIVEN / WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/PAR-13")
                        .header(IDEMPOTENCY_HEADER, "idem-1")
                        .header(USER_ID_HEADER, "usr-admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + VALID_REASON + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(parameterService);
    }

    /**
     * GET /{key} returns 404 with ErrorApi when parameter does not exist.
     */
    @Test
    @DisplayName("findByKey returns 404 with ErrorApi when parameter does not exist")
    public void findByKey_nonExistingParameter_returns404NotFound() throws Exception {
        // GIVEN
        when(parameterService.findByKey("PAR-99")).thenThrow(new ParameterNotFoundException("PAR-99"));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/PAR-99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Parameter not found with key: PAR-99"));
    }

    /**
     * Without page and size the history keeps the bare array the front end reads today.
     */
    @Test
    @DisplayName("findHistoryByKey without page and size returns the whole history as a bare array")
    void findHistoryByKey_noPagingParams_returnsBareArray() throws Exception {
        // GIVEN
        ParameterHistoryResponseDto newest = ParameterHistoryResponseDto.builder()
                .version(2).value(4).previousValue(3).reason("Adjusted").changedBy("admin-001").build();
        ParameterHistoryResponseDto oldest = ParameterHistoryResponseDto.builder()
                .version(1).value(3).reason("Seed").changedBy("system").build();
        when(parameterService.findHistoryByKey("PAR-13")).thenReturn(List.of(newest, oldest));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/PAR-13/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].version").value(2))
                .andExpect(jsonPath("$[0].previous_value").value(3))
                .andExpect(jsonPath("$[1].version").value(1))
                .andExpect(jsonPath("$.content").doesNotExist());
        verify(parameterService, never()).findHistoryByKey(anyString(), any(PageQueryDto.class));
    }

    /**
     * GET /{key}/history with page returns 200 with the version page.
     */
    @Test
    @DisplayName("findHistoryByKey with page returns 200 with a page of history entries")
    public void findHistoryByKey_existingParameter_returns200WithHistory() throws Exception {
        // GIVEN
        ParameterHistoryResponseDto entry =
                ParameterHistoryResponseDto.builder()
                        .version(2)
                        .value(4)
                        .previousValue(3)
                        .reason("Adjusted after feedback")
                        .changedBy("admin-001")
                        .build();

        when(parameterService.findHistoryByKey(eq("PAR-13"), any(PageQueryDto.class)))
                .thenReturn(PageDto.of(List.of(entry), 0, 10, 1));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/PAR-13/history").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].version").value(2))
                .andExpect(jsonPath("$.content[0].value").value(4))
                .andExpect(jsonPath("$.content[0].previous_value").value(3))
                .andExpect(jsonPath("$.content[0].reason").value("Adjusted after feedback"))
                .andExpect(jsonPath("$.content[0].changed_by").value("admin-001"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    /**
     * GET /{key}/history binds page and size and leaves the default size to the service.
     */
    @Test
    @DisplayName("findHistoryByKey binds page and size from the query string and passes them to the service")
    void findHistoryByKey_pageAndSizeParams_arePassedToTheService() throws Exception {
        // GIVEN
        ArgumentCaptor<PageQueryDto> captor = ArgumentCaptor.forClass(PageQueryDto.class);
        when(parameterService.findHistoryByKey(eq("PAR-13"), any(PageQueryDto.class)))
                .thenReturn(PageDto.of(List.of(), 3, 5, 0));

        // WHEN
        mockMvc.perform(get(BASE_URL + "/PAR-13/history").param("page", "3").param("size", "5"))
                .andExpect(status().isOk());

        // THEN
        verify(parameterService).findHistoryByKey(eq("PAR-13"), captor.capture());
        assertEquals(3, captor.getValue().resolvedPage());
        assertEquals(5, captor.getValue().resolvedSize(10));
    }

    /**
     * With page alone the history page keeps page 0 and the default size of 10.
     */
    @Test
    @DisplayName("findHistoryByKey with only page resolves page 0 and default size 10")
    void findHistoryByKey_onlyPageParam_resolvesDefaults() throws Exception {
        // GIVEN
        ArgumentCaptor<PageQueryDto> captor = ArgumentCaptor.forClass(PageQueryDto.class);
        when(parameterService.findHistoryByKey(eq("PAR-13"), any(PageQueryDto.class)))
                .thenReturn(PageDto.of(List.of(), 0, 10));

        // WHEN
        mockMvc.perform(get(BASE_URL + "/PAR-13/history").param("page", "0")).andExpect(status().isOk());

        // THEN
        verify(parameterService).findHistoryByKey(eq("PAR-13"), captor.capture());
        assertEquals(0, captor.getValue().resolvedPage());
        assertEquals(10, captor.getValue().resolvedSize(10));
    }

    /**
     * Invalid paging on history is a 400 problem+json, even for an unknown key.
     */
    @ParameterizedTest(name = "{0}={1} -> 400")
    @CsvSource({"size,101", "size,0", "size,-1", "size,abc", "page,-1", "page,abc", "page,1000001"})
    @DisplayName("findHistoryByKey rejects invalid paging with 400 problem+json and never calls the service")
    void findHistoryByKey_invalidPaging_returns400ProblemJson(String name, String value) throws Exception {
        // GIVEN
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/PAR-99/history").param(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(parameterService);
    }

    /**
     * GET /{key}/history returns 404 with ErrorApi when parameter does not exist.
     */
    @Test
    @DisplayName("findHistoryByKey returns 404 with ErrorApi when parameter does not exist")
    public void findHistoryByKey_nonExistingKey_returns404NotFound() throws Exception {
        // GIVEN
        when(parameterService.findHistoryByKey("PAR-99")).thenThrow(new ParameterNotFoundException("PAR-99"));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/PAR-99/history"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Parameter not found with key: PAR-99"));
    }

    /**
     * PUT /{key} with validation error returns 400 with structured errors array.
     */
    @Test
    @DisplayName("update with invalid parameter value returns 400 with structured errors array")
    public void update_invalidValue_returns400WithStructuredErrors() throws Exception {
        // GIVEN
        Map<String, Object> errorItem = Map.of(
                "field", "value",
                "code", "BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE",
                "params", Map.of("min", 1, "max", 100),
                "message", "Value must be between 1 and 100"
        );
        InvalidParameterValueException ex = new InvalidParameterValueException(
                BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE,
                Map.of("key", "PAR-03"),
                List.of(errorItem),
                "Value must be between 1 and 100"
        );
        when(parameterService.update(eq("PAR-03"), any(UpdateParameterRequestDto.class), anyString(), any()))
                .thenThrow(ex);

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/PAR-03")
                        .header(IDEMPOTENCY_HEADER, "idem-123")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("150", VALID_REASON)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("value"))
                .andExpect(jsonPath("$.errors[0].code").value("BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[0].params.min").value(1))
                .andExpect(jsonPath("$.errors[0].params.max").value(100))
                .andExpect(jsonPath("$.errors[0].message").value("Value must be between 1 and 100"));
    }
    /**
     * DELETE /{key} returns 200 with the deprecated parameter response.
     */
    @Test
    @DisplayName("deleteByKey returns 200 with DEPRECATED status")
    public void deleteByKey_existingKey_returns200WithDeprecatedStatus() throws Exception {
        // GIVEN
        ParameterResponseDto response = ParameterResponseDto.builder()
                .key("PAR-13")
                .status("DEPRECATED")
                .value(3)
                .version(2)
                .build();
        when(parameterService.deleteByKey("PAR-13", "admin-1")).thenReturn(response);

        // WHEN / THEN
        mockMvc.perform(delete(BASE_URL + "/PAR-13")
                        .header(USER_ID_HEADER, "admin-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("PAR-13"))
                .andExpect(jsonPath("$.status").value("DEPRECATED"))
                .andExpect(jsonPath("$.version").value(2));
        verify(parameterService).deleteByKey("PAR-13", "admin-1");
    }

    /**
     * DELETE /{key} returns 404 when key is not found.
     */
    @Test
    @DisplayName("deleteByKey returns 404 when key is not found")
    public void deleteByKey_nonExistingKey_returns404NotFound() throws Exception {
        // GIVEN
        when(parameterService.deleteByKey("PAR-99", "admin-1"))
                .thenThrow(new ParameterNotFoundException("PAR-99"));

        // WHEN / THEN
        mockMvc.perform(delete(BASE_URL + "/PAR-99")
                        .header(USER_ID_HEADER, "admin-1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Parameter not found with key: PAR-99"));
    }
}