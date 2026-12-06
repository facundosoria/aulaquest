package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.common.exceptions.ExternalServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PlatformOrganizationSummaryRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.OrganizationSummaryExportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("PlatformOrganizationSummaryExportController")
class PlatformOrganizationSummaryExportControllerTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final String BASE_URL =
            "/api/backoffice/platform/organizations/" + ORGANIZATION_ID + "/summary-exports";

    @Mock
    private OrganizationSummaryExportService organizationSummaryExportService;

    @Mock
    private ReportExportService reportExportService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PlatformOrganizationSummaryExportController(
                        organizationSummaryExportService, reportExportService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("POST passes the organization of the path and the period, and answers 202 with the job location")
    void requestExport_validPeriod_returns202() throws Exception {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        when(organizationSummaryExportService.requestPlatformExport(eq(ORGANIZATION_ID),
                any(PlatformOrganizationSummaryRequestDto.class)))
                .thenReturn(ExportJobResponseDto.builder()
                        .jobId(jobId)
                        .status(ExportStatus.PENDING)
                        .exportType(ExportType.ORGANIZATION_SUMMARY)
                        .format(ExportFormat.PDF)
                        .build());

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-10-01\",\"to\":\"2026-10-31\",\"language\":\"en\"}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string(HttpHeaders.LOCATION, BASE_URL + "/" + jobId))
                .andExpect(jsonPath("$.job_id").value(jobId.toString()))
                .andExpect(jsonPath("$.export_type").value("ORGANIZATION_SUMMARY"));
        ArgumentCaptor<PlatformOrganizationSummaryRequestDto> request =
                ArgumentCaptor.forClass(PlatformOrganizationSummaryRequestDto.class);
        verify(organizationSummaryExportService).requestPlatformExport(eq(ORGANIZATION_ID), request.capture());
        assertEquals(LocalDate.of(2026, 10, 1), request.getValue().getFrom());
        assertEquals(LocalDate.of(2026, 10, 31), request.getValue().getTo());
        assertEquals("en", request.getValue().getLanguage());
    }

    @Test
    @DisplayName("POST serializes a course-service 503 problem without creating a job location")
    void requestExport_courseServiceUnavailable_returnsSanitizedProblem() throws Exception {
        // GIVEN
        String detail = "The courses of the report could not be verified";
        when(organizationSummaryExportService.requestPlatformExport(eq(ORGANIZATION_ID),
                any(PlatformOrganizationSummaryRequestDto.class)))
                .thenThrow(new ExternalServiceUnavailableException("course-service", detail, null));

        // WHEN
        ResultActions response = mockMvc.perform(post(BASE_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"from\":\"2026-10-01\",\"to\":\"2026-10-31\"}"));

        // THEN
        response.andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.params.dependency").value("course-service"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    @DisplayName("POST without the end of the period is refused with 400 before the service")
    void requestExport_missingTo_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-10-01\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(organizationSummaryExportService);
    }

    @Test
    @DisplayName("POST with an unsupported language is refused with 400 before the service")
    void requestExport_unsupportedLanguage_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-10-01\",\"to\":\"2026-10-31\",\"language\":\"fr\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(organizationSummaryExportService);
    }

    @Test
    @DisplayName("GET of a job reads it under the organization of the path")
    void getExportJob_job_returnsItsStatus() throws Exception {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        when(reportExportService.getPlatformSummaryJob(ORGANIZATION_ID, jobId))
                .thenReturn(ExportJobResponseDto.builder().jobId(jobId).status(ExportStatus.COMPLETED).build());

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/" + jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("GET download returns the PDF as an attachment")
    void downloadExport_completedJob_returnsThePdf() throws Exception {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        when(reportExportService.downloadPlatformSummary(ORGANIZATION_ID, jobId))
                .thenReturn(ExportDownloadDto.builder()
                        .fileName("summary.pdf")
                        .contentType("application/pdf")
                        .content(new byte[] {1, 2, 3})
                        .build());

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/" + jobId + "/download"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"summary.pdf\""))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
                .andExpect(content().bytes(new byte[] {1, 2, 3}));
    }
}
