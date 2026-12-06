package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertHistoryPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The sort parameter of the alert histories goes through the real Gateway filter, security and
 * validation; only the history service is mocked, at the boundary of the controller.
 */
@Tag("integration")
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
@DisplayName("AlertHistoryController: sort parameter of the alert histories")
class AlertHistorySortControllerTest {

    private static final String ALERTS = "/api/backoffice/reports/alerts/page";
    private static final String MANUAL = "/api/backoffice/reports/alerts/manual/page";
    private static final String ADMIN_ID = "c0c5941e-b886-5f54-944d-cad965f6909f";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private AlertHistoryService history;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        when(history.alerts(any(AlertPageQueryDto.class)))
                .thenReturn(new AlertPageDto<AlertResponseDto>(List.of(), 0, 10, 0));
        when(history.manual(any(AlertPageQueryDto.class)))
                .thenReturn(new AlertPageDto<ManualAlertResponseDto>(List.of(), 0, 10, 0));
    }

    private MockHttpServletRequestBuilder admin(final String path, final String sort) {
        final MockHttpServletRequestBuilder request = get(path)
                .header("X-Principal-Type", "user").header("X-User-Id", ADMIN_ID).header("X-User-Roles", "ADMIN");
        return sort == null ? request : request.param("sort", sort);
    }

    @ParameterizedTest
    @ValueSource(strings = {"indicator", "status,desc", "current_value,asc", "triggered_at,DESC", "NOTIFIED_AT",
            "", "  "})
    @DisplayName("alerts forwards a valid or blank sort to the service")
    void alerts_validOrBlankSort_forwardsItToTheService(final String sort) throws Exception {
        // GIVEN / WHEN
        mvc.perform(admin(ALERTS, sort)).andExpect(status().isOk());

        // THEN
        final ArgumentCaptor<AlertPageQueryDto> captor = ArgumentCaptor.forClass(AlertPageQueryDto.class);
        verify(history).alerts(captor.capture());
        assertEquals(sort, captor.getValue().getSort());
    }

    @Test
    @DisplayName("alerts without sort forwards a null sort, so the current order applies")
    void alerts_withoutSort_forwardsNull() throws Exception {
        // GIVEN / WHEN
        mvc.perform(admin(ALERTS, null)).andExpect(status().isOk());

        // THEN
        final ArgumentCaptor<AlertPageQueryDto> captor = ArgumentCaptor.forClass(AlertPageQueryDto.class);
        verify(history).alerts(captor.capture());
        assertNull(captor.getValue().getSort());
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "course_id", "status,up", "status,asc,desc", "unknown"})
    @DisplayName("alerts rejects an unknown field or direction with 400 problem+json, without calling the service")
    void alerts_invalidSort_returns400WithoutCallingTheService(final String sort) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin(ALERTS, sort))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("sort must be one of indicator, status, current_value, "
                        + "triggered_at or notified_at, optionally followed by ,asc or ,desc"));
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "notices_count,desc", "CREATED_AT,asc", "", "  "})
    @DisplayName("manual forwards a valid or blank sort to the service")
    void manual_validOrBlankSort_forwardsItToTheService(final String sort) throws Exception {
        // GIVEN / WHEN
        mvc.perform(admin(MANUAL, sort)).andExpect(status().isOk());

        // THEN
        final ArgumentCaptor<AlertPageQueryDto> captor = ArgumentCaptor.forClass(AlertPageQueryDto.class);
        verify(history).manual(captor.capture());
        assertEquals(sort, captor.getValue().getSort());
    }

    @ParameterizedTest
    @ValueSource(strings = {"indicator", "status", "notified_at", "title,sideways", "unknown"})
    @DisplayName("manual rejects an unknown field or direction with 400 problem+json, without calling the service")
    void manual_invalidSort_returns400WithoutCallingTheService(final String sort) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin(MANUAL, sort))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("sort must be one of title, notices_count or created_at, "
                        + "optionally followed by ,asc or ,desc"));
        verifyNoInteractions(history);
    }

    @Test
    @DisplayName("alerts forwards a valid indicator filter to the service")
    void alerts_validIndicator_forwardsItToTheService() throws Exception {
        // GIVEN / WHEN
        mvc.perform(admin(ALERTS, null).param("indicator", "FAILURE_RATE")).andExpect(status().isOk());

        // THEN
        final ArgumentCaptor<AlertPageQueryDto> captor = ArgumentCaptor.forClass(AlertPageQueryDto.class);
        verify(history).alerts(captor.capture());
        final AlertHistoryPageQueryDto forwarded = (AlertHistoryPageQueryDto) captor.getValue();
        assertEquals(AlertIndicator.FAILURE_RATE, forwarded.getIndicator());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    @DisplayName("alerts without an indicator or with a blank one applies no indicator filter")
    void alerts_blankIndicator_forwardsNoFilter(final String indicator) throws Exception {
        // GIVEN / WHEN
        mvc.perform(admin(ALERTS, null).param("indicator", indicator)).andExpect(status().isOk());

        // THEN
        final ArgumentCaptor<AlertPageQueryDto> captor = ArgumentCaptor.forClass(AlertPageQueryDto.class);
        verify(history).alerts(captor.capture());
        assertNull(((AlertHistoryPageQueryDto) captor.getValue()).getIndicator());
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNKNOWN", "failure_rate", "FAILURE_RATE,DROPOUT_RATE"})
    @DisplayName("alerts rejects an unknown indicator with 400 problem+json, without calling the service")
    void alerts_invalidIndicator_returns400WithoutCallingTheService(final String indicator) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin(ALERTS, null).param("indicator", indicator))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(history);
    }}
