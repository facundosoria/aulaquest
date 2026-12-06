package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterExportType;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterExportService;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the parameters download. The role rules are covered by the
 * authorization matrix and the content by the service, so here only the type
 * and format parameters, the headers and the error mapping are checked.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class ParameterExportControllerTest {

    private static final String EXPORT_URL = "/api/backoffice/parameters/export";
    private static final byte[] BYTES = {1, 2, 3};

    @Mock
    private ParameterExportService parameterExportService;

    @Mock
    private GlobalParameterService parameterService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ExportFileWriters writers = new ExportFileWriters(List.of(
                new CsvFileWriter(new CsvStreamGeneratorImpl()),
                new PdfFileWriter(new PdfStreamGeneratorImpl()),
                new ExcelFileWriter(new ExcelStreamGeneratorImpl())));
        // Both controllers share the base path, as in the application.
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ParameterExportController(parameterExportService, writers),
                        new ParameterController(parameterService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static ExportDownloadDto download(String fileName, String contentType) {
        return ExportDownloadDto.builder().fileName(fileName).contentType(contentType).content(BYTES).build();
    }

    @Test
    @DisplayName("GET /parameters/export without format downloads the CSV, never cached")
    void exportParameters_withoutFormat_downloadsCsv() throws Exception {
        // GIVEN
        when(parameterExportService.export(ParameterExportType.SYSTEM, ExportFormat.CSV))
                .thenReturn(download("export_parameters_system_20261022_101500.csv", "text/csv; charset=UTF-8"));

        // WHEN
        ResultActions result = mockMvc.perform(get(EXPORT_URL).param("type", "SYSTEM"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"export_parameters_system_20261022_101500.csv\""))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().bytes(BYTES));
    }

    @ParameterizedTest(name = "format={0} -> {1}")
    @CsvSource({"pdf,PDF", "Xlsx,XLSX", "' CSV ',CSV"})
    @DisplayName("GET /parameters/export reads the format ignoring case and blanks")
    void exportParameters_formatInAnyCase_usesThatFormat(String format, ExportFormat expected) throws Exception {
        // GIVEN
        when(parameterExportService.export(ParameterExportType.COURSE, expected))
                .thenReturn(download("export_parameters_course_20261022_101500.bin", "application/octet-stream"));

        // WHEN
        ResultActions result = mockMvc.perform(get(EXPORT_URL).param("type", "COURSE").param("format", format));

        // THEN
        result.andExpect(status().isOk());
        verify(parameterExportService).export(ParameterExportType.COURSE, expected);
    }

    @ParameterizedTest(name = "type={0} -> {1}")
    @CsvSource({"system,SYSTEM", "Course,COURSE", "' SYSTEM ',SYSTEM"})
    @DisplayName("GET /parameters/export reads the type ignoring case and blanks")
    void exportParameters_typeInAnyCase_usesThatType(String type, ParameterExportType expected) throws Exception {
        // GIVEN
        when(parameterExportService.export(expected, ExportFormat.CSV))
                .thenReturn(download("export_parameters.csv", "text/csv; charset=UTF-8"));

        // WHEN
        ResultActions result = mockMvc.perform(get(EXPORT_URL).param("type", type));

        // THEN
        result.andExpect(status().isOk());
        verify(parameterExportService).export(expected, ExportFormat.CSV);
    }

    @ParameterizedTest(name = "type=[{0}]")
    @CsvSource(value = {"all", "json", "'  '"})
    @DisplayName("GET /parameters/export with an unknown type answers 400 listing the types")
    void exportParameters_unknownType_returns400WithTheTypes(String type) throws Exception {
        // GIVEN / WHEN
        ResultActions result = mockMvc.perform(get(EXPORT_URL).param("type", type));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("type must be one of SYSTEM, COURSE")));
        verifyNoInteractions(parameterExportService);
    }

    @Test
    @DisplayName("GET /parameters/export without type answers 400: there is no default tab")
    void exportParameters_withoutType_returns400() throws Exception {
        // GIVEN / WHEN
        ResultActions result = mockMvc.perform(get(EXPORT_URL).param("format", "PDF"));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("type must be one of SYSTEM, COURSE")));
        verifyNoInteractions(parameterExportService);
    }

    @Test
    @DisplayName("GET /parameters/export with an unknown format answers 400 listing the formats")
    void exportParameters_unknownFormat_returns400WithTheFormats() throws Exception {
        // GIVEN / WHEN
        ResultActions result = mockMvc.perform(get(EXPORT_URL).param("type", "SYSTEM").param("format", "DOC"));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("format must be one of CSV, PDF, XLSX")));
        verifyNoInteractions(parameterExportService);
    }

    @Test
    @DisplayName("The file name is made safe for the header before it is sent")
    void exportParameters_unsafeFileName_isSanitized() throws Exception {
        // GIVEN
        when(parameterExportService.export(any(), any()))
                .thenReturn(download("export \"parameters\"; x.csv", "text/csv; charset=UTF-8"));

        // WHEN
        ResultActions result = mockMvc.perform(get(EXPORT_URL).param("type", "COURSE"));

        // THEN
        result.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"export__parameters___x.csv\""));
    }

    @Test
    @DisplayName("The literal /export wins over /{key}, and a key still reaches the key endpoint")
    void exportParameters_sharedBasePath_doesNotShadowTheKeyEndpoint() throws Exception {
        // GIVEN
        when(parameterExportService.export(ParameterExportType.SYSTEM, ExportFormat.CSV))
                .thenReturn(download("export_parameters_system.csv", "text/csv; charset=UTF-8"));
        when(parameterService.findByKey("PAR-01")).thenReturn(ParameterResponseDto.builder().key("PAR-01").build());

        // WHEN
        ResultActions export = mockMvc.perform(get(EXPORT_URL).param("type", "SYSTEM"));
        ResultActions byKey = mockMvc.perform(get("/api/backoffice/parameters/PAR-01"));

        // THEN
        export.andExpect(status().isOk()).andExpect(content().bytes(BYTES));
        byKey.andExpect(status().isOk());
        verify(parameterService).findByKey("PAR-01");
        verify(parameterService, never()).findByKey("export");
    }
}
