package ar.edu.utn.frc.tup.p4.reporting.controllers.kpi;

import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.CsvFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.CsvStreamGeneratorImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ExcelFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ExcelStreamGeneratorImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.PdfFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.PdfStreamGeneratorImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the CSAT KPI downloads (HU22). The role rules are covered by
 * the authorization matrix and the scope by the service, so here only the
 * format parameter, the headers and the error mapping are checked.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class CsatKpiExportControllerTest {

    private static final String COURSE_ID = "C-1";
    private static final String COURSE_URL = "/api/backoffice/reports/courses/{courseId}/kpis/export";
    private static final String PLATFORM_URL = "/api/backoffice/reports/platform/kpis/export";
    private static final byte[] BYTES = {1, 2, 3};

    @Mock
    private CsatKpiExportService csatKpiExportService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ExportFileWriters writers = new ExportFileWriters(List.of(
                new CsvFileWriter(new CsvStreamGeneratorImpl()),
                new PdfFileWriter(new PdfStreamGeneratorImpl()),
                new ExcelFileWriter(new ExcelStreamGeneratorImpl())));
        mockMvc = MockMvcBuilders
                .standaloneSetup(new CsatKpiExportController(csatKpiExportService, writers))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static ExportDownloadDto download(String fileName, String contentType) {
        return ExportDownloadDto.builder().fileName(fileName).contentType(contentType).content(BYTES).build();
    }

    @Test
    @DisplayName("GET /courses/{courseId}/kpis/export without format downloads the CSV, never cached")
    void exportCourseKpis_withoutFormat_downloadsCsv() throws Exception {
        // GIVEN
        when(csatKpiExportService.exportCourse(COURSE_ID, ExportFormat.CSV))
                .thenReturn(download("export_csat_kpis_20261022_101500.csv", "text/csv; charset=UTF-8"));

        // WHEN
        ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"export_csat_kpis_20261022_101500.csv\""))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().bytes(BYTES));
    }

    @ParameterizedTest(name = "format={0} -> {1}")
    @CsvSource({"pdf,PDF", "Xlsx,XLSX", "' CSV ',CSV"})
    @DisplayName("GET /courses/{courseId}/kpis/export reads the format ignoring case and blanks")
    void exportCourseKpis_formatInAnyCase_usesThatFormat(String format, ExportFormat expected) throws Exception {
        // GIVEN
        when(csatKpiExportService.exportCourse(COURSE_ID, expected))
                .thenReturn(download("export_csat_kpis_20261022_101500.bin", "application/octet-stream"));

        // WHEN
        ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID).param("format", format));

        // THEN
        result.andExpect(status().isOk());
        verify(csatKpiExportService).exportCourse(COURSE_ID, expected);
    }

    @Test
    @DisplayName("GET /courses/{courseId}/kpis/export with an unknown format answers 400 listing the formats")
    void exportCourseKpis_unknownFormat_returns400WithTheFormats() throws Exception {
        // GIVEN / WHEN
        ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID).param("format", "DOC"));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("format must be one of CSV, PDF, XLSX")));
        verifyNoInteractions(csatKpiExportService);
    }

    @Test
    @DisplayName("GET /courses/{courseId}/kpis/export with a blank course id answers 400")
    void exportCourseKpis_blankCourseId_returns400() throws Exception {
        // GIVEN / WHEN
        ResultActions result = mockMvc.perform(get(COURSE_URL, " "));

        // THEN
        result.andExpect(status().isBadRequest());
        verifyNoInteractions(csatKpiExportService);
    }

    @Test
    @DisplayName("The file name is made safe for the header before it is sent")
    void exportCourseKpis_unsafeFileName_isSanitized() throws Exception {
        // GIVEN
        when(csatKpiExportService.exportCourse(anyString(), any()))
                .thenReturn(download("export \"kpis\"; x.csv", "text/csv; charset=UTF-8"));

        // WHEN
        ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID));

        // THEN
        result.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"export__kpis___x.csv\""));
    }

    @Test
    @DisplayName("GET /platform/kpis/export downloads the requested format, never cached")
    void exportPlatformKpis_xlsx_downloadsThePlatformFile() throws Exception {
        // GIVEN
        String xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        when(csatKpiExportService.exportPlatform(ExportFormat.XLSX))
                .thenReturn(download("export_csat_kpis_20261022_101500.xlsx", xlsx));

        // WHEN
        ResultActions result = mockMvc.perform(get(PLATFORM_URL).param("format", "xlsx"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, xlsx))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().bytes(BYTES));
    }

    @Test
    @DisplayName("GET /platform/kpis/export with an unknown format answers 400")
    void exportPlatformKpis_unknownFormat_returns400() throws Exception {
        // GIVEN / WHEN
        ResultActions result = mockMvc.perform(get(PLATFORM_URL).param("format", "json"));

        // THEN
        result.andExpect(status().isBadRequest());
        verifyNoInteractions(csatKpiExportService);
    }
}
