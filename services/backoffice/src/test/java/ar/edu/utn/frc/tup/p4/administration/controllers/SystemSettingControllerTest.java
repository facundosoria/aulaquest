package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.settings.SystemSettingResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit tests of the HTTP mapping and validation of {@link SystemSettingController}.
 * Authorization by role is covered in SystemSettingControllerSecurityTest.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("SystemSettingController")
class SystemSettingControllerTest {

    /** Base path of the endpoints (default private path). */
    private static final String BASE_URL = "/api/backoffice/system-settings";

    /** Actor header, injected by the gateway. */
    private static final String USER_ID_HEADER = "X-User-Id";

    /** Mocked use case port. */
    @Mock
    private SystemSettingService systemSettingService;

    /** Controller under test. */
    @InjectMocks
    private SystemSettingController controller;

    /** MockMvc over the controller alone. */
    private MockMvc mockMvc;

    /**
     * Builds a standalone MockMvc with GlobalExceptionHandler before each test.
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .addPlaceholderValue("app.api.private-path", "/api/backoffice")
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET lists the settings with SYS-05 as a snake_case object")
    void findAll_existingSettings_returnsWireValues() throws Exception {
        // GIVEN
        when(systemSettingService.findAll()).thenReturn(List.of(
                new SystemSettingResponseDto("SYS-01", "es", 1),
                new SystemSettingResponseDto("SYS-05", Map.of("min_days", 7), 2)));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key").value("SYS-01"))
                .andExpect(jsonPath("$[0].value").value("es"))
                .andExpect(jsonPath("$[1].value.min_days").value(7))
                .andExpect(jsonPath("$[1].version").value(2));
    }

    @Test
    @DisplayName("PUT passes key, value and actor to the service")
    void update_validBody_delegates() throws Exception {
        // GIVEN
        when(systemSettingService.update("SYS-03", "yyyy-MM-dd", "admin-1"))
                .thenReturn(new SystemSettingResponseDto("SYS-03", "yyyy-MM-dd", 2));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-03")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": \"yyyy-MM-dd\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("yyyy-MM-dd"))
                .andExpect(jsonPath("$.version").value(2));
        verify(systemSettingService).update("SYS-03", "yyyy-MM-dd", "admin-1");
    }

    @Test
    @DisplayName("PUT without a value passes null to the service, whose rule answers 400")
    void update_missingValue_returns400() throws Exception {
        // GIVEN only SYS-07 takes null; the rule of any other key rejects it
        when(systemSettingService.update("SYS-03", null, "admin-1"))
                .thenThrow(new InvalidParameterValueException("Value is mandatory"));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-03")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Value is mandatory"));
        verify(systemSettingService).update("SYS-03", null, "admin-1");
    }

    @Test
    @DisplayName("PUT with a value that breaks its rule answers 400 with the message")
    void update_invalidValue_returns400WithMessage() throws Exception {
        // GIVEN
        when(systemSettingService.update(eq("SYS-01"), any(), anyString()))
                .thenThrow(new InvalidParameterValueException("Value for SYS-01 must be es, en or pt"));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-01")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": \"fr\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Value for SYS-01 must be es, en or pt"));
    }

    @Test
    @DisplayName("PUT of an unknown key answers 404 naming the system setting")
    void update_unknownKey_returns404WithMessage() throws Exception {
        // GIVEN
        when(systemSettingService.update(eq("SYS-99"), any(), anyString()))
                .thenThrow(new ResourceNotFoundException("System setting not found with key: SYS-99"));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-99")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": \"es\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("System setting not found with key: SYS-99"));
    }

    @Test
    @DisplayName("PUT without X-User-Id passes no actor and answers 400 naming the header")
    void update_missingActorHeader_returns400WithMessage() throws Exception {
        // GIVEN
        when(systemSettingService.update(eq("SYS-01"), any(), isNull()))
                .thenThrow(new IllegalArgumentException("Missing required header X-User-Id"));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": \"en\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing required header X-User-Id"));
        verify(systemSettingService).update("SYS-01", "en", null);
    }

    @Test
    @DisplayName("PUT with an explicit null value answers 400 like a missing one")
    void update_nullValue_returns400() throws Exception {
        // GIVEN
        when(systemSettingService.update("SYS-03", null, "admin-1"))
                .thenThrow(new InvalidParameterValueException("Value is mandatory"));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-03")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Value is mandatory"));
    }

    @Test
    @DisplayName("PUT SYS-07 with a null value reaches the service to remove the logo")
    void update_nullLogo_returns200() throws Exception {
        // GIVEN
        when(systemSettingService.update("SYS-07", null, "admin-1"))
                .thenReturn(SystemSettingResponseDto.builder().key("SYS-07").value(null).version(3).build());

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-07")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-07"))
                .andExpect(jsonPath("$.value").doesNotExist())
                .andExpect(jsonPath("$.version").value(3));
        verify(systemSettingService).update("SYS-07", null, "admin-1");
    }

    @Test
    @DisplayName("PUT saved by another admin first answers 409 with the message")
    void update_concurrentSave_returns409WithMessage() throws Exception {
        // GIVEN
        when(systemSettingService.update(eq("SYS-01"), any(), anyString()))
                .thenThrow(new BusinessConflictException(
                        "System setting SYS-01 was modified by another user; reload and try again"));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL + "/SYS-01")
                        .header(USER_ID_HEADER, "admin-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": \"en\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("System setting SYS-01 was modified by another user; reload and try again"));
    }
}
