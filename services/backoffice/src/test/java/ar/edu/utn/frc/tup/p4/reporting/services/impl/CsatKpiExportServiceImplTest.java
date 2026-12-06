package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiService;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for CsatKpiExportServiceImpl")
class CsatKpiExportServiceImplTest {

    private static final String COURSE_ID = "3f2b6c1e-9a7d-4e21-8b5f-0c6d2a1e9f44";
    private static final String OTHER_COURSE = "C-2";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-22T10:15:00Z"), ZoneOffset.UTC);
    private static final ExportFileWriters WRITERS = new ExportFileWriters(List.of(
            new CsvFileWriter(new CsvStreamGeneratorImpl()),
            new PdfFileWriter(new PdfStreamGeneratorImpl()),
            new ExcelFileWriter(new ExcelStreamGeneratorImpl())));

    @Mock
    private CsatKpiService csatKpiService;

    @Mock
    private ExportNameResolver nameResolver;

    /** Synchronous audit boundary, called before returning a file. */
    @Mock
    private ExportAuditor exportAuditor;

    /** Mocked registry retaining the existing format fixtures. */
    @Mock
    private ExportFileWriters fileWriters;

    /** Mocked generation clock. */
    @Mock
    private Clock clock;

    /** Audit storage must stay untouched without an organization. */
    @Mock
    private AuditRecorder recorder;

    /** Trusted identity must not be resolved for skipped audits. */
    @Mock
    private AuditActorResolver actorResolver;

    /** Correlation must not be resolved for skipped audits. */
    @Mock
    private AuditCorrelationResolver correlationResolver;

    /** Tenant scope must not be applied for skipped audits. */
    @Mock
    private TenantContext tenantContext;

    /** Cover of the PDF file; null keeps the plain table in these tests. */
    @Mock
    private ExportReportMetaFactory reportMetaFactory;

    /** Export service under test. */
    @InjectMocks
    private CsatKpiExportServiceImpl service;

    /** Configures optional fixtures for valid and rejected requests. */
    @BeforeEach
    void setUp() {
        lenient().when(fileWriters.writerFor(any())).thenAnswer(call -> WRITERS.writerFor(call.getArgument(0)));
        lenient().when(clock.instant()).thenReturn(CLOCK.instant());
        lenient().when(clock.getZone()).thenReturn(CLOCK.getZone());
    }

    static Stream<ExportFormat> supportedFormats() {
        return WRITERS.supported().stream();
    }

    private static CsatKpiDto available(String courseId) {
        return CsatKpiDto.builder()
                .courseId(courseId)
                .distribution(Map.of(1, 1L, 2, 2L, 3, 3L, 4, 4L, 5, 5L))
                .responses(15L)
                .abstentions(2L)
                .satisfiedPct(new BigDecimal("60.0"))
                .detractorPct(new BigDecimal("20.0"))
                .build();
    }

    // Hidden DTOs that still carry sentinel values: no file may show any of them.
    private static CsatKpiDto hidden(String courseId, boolean insufficient) {
        return CsatKpiDto.builder()
                .courseId(courseId)
                .distribution(Map.of(1, 101L, 2, 102L, 3, 103L, 4, 104L, 5, 105L))
                .responses(4L)
                .abstentions(777L)
                .satisfiedPct(new BigDecimal("91.3"))
                .detractorPct(new BigDecimal("8.7"))
                .insufficientSample(insufficient)
                .availableAfterCourseClose(!insufficient)
                .build();
    }

    private static String textOf(ExportFormat format, byte[] content) throws IOException {
        return switch (format) {
            case CSV -> new String(content, StandardCharsets.UTF_8);
            case PDF -> pdfText(content);
            case XLSX -> xlsxText(content);
        };
    }

    private static String pdfText(byte[] content) throws IOException {
        PdfReader reader = new PdfReader(content);
        try {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        } finally {
            reader.close();
        }
    }

    private static String xlsxText(byte[] content) throws IOException {
        DataFormatter formatter = new DataFormatter();
        StringBuilder text = new StringBuilder();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            for (Row row : workbook.getSheetAt(0)) {
                for (Cell cell : row) {
                    text.append(formatter.formatCellValue(cell)).append('\t');
                }
                text.append('\n');
            }
        }
        return text.toString();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ExportFormat.class)
    @DisplayName("exportCourse returns the Content-Type, the extension and a non-empty file for each format")
    void exportCourse_eachFormat_returnsTheFileOfThatFormat(ExportFormat format) {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.of("Programación IV"));

        // WHEN
        ExportDownloadDto download = service.exportCourse(COURSE_ID, format);

        // THEN
        assertEquals(WRITERS.writerFor(format).contentType(), download.getContentType());
        assertEquals("export_csat_kpis_programacion-iv_20261022_101500." + WRITERS.writerFor(format).extension(),
                download.getFileName());
        assertTrue(download.getContent().length > 0);
    }

    @Test
    @DisplayName("exportCourse never puts the course id in the file name, even without a name")
    void exportCourse_courseWithoutName_leavesTheIdOutOfTheFileName() throws IOException {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.of(COURSE_ID));

        // WHEN
        ExportDownloadDto download = service.exportCourse(COURSE_ID, ExportFormat.CSV);

        // THEN
        assertEquals("export_csat_kpis_20261022_101500.csv", download.getFileName());
        String csv = textOf(ExportFormat.CSV, download.getContent());
        assertFalse(csv.contains(COURSE_ID));
        assertTrue(csv.contains("Curso sin nombre"));
    }

    @Test
    @DisplayName("The CSV carries the headers and the row of the course")
    void exportCourse_csv_carriesHeadersAndRow() throws IOException {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.of("Programación IV"));

        // WHEN
        String csv = textOf(ExportFormat.CSV, service.exportCourse(COURSE_ID, ExportFormat.CSV).getContent());

        // THEN
        assertTrue(csv.contains("Curso,Estado,Satisfacción (%),Detractores (%),Respuestas,Abstenciones"));
        assertTrue(csv.contains("Programación IV,Disponible,60.0,20.0,15,2,1,2,3,4,5"));
    }

    @Test
    @DisplayName("The PDF carries the headers and the state of the course")
    void exportCourse_pdf_carriesHeadersAndState() throws IOException {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.empty());

        // WHEN
        String pdf = textOf(ExportFormat.PDF, service.exportCourse(COURSE_ID, ExportFormat.PDF).getContent());

        // THEN
        // 19 columns narrow the cells, so a header may wrap: compare the text without line breaks
        String flat = pdf.replaceAll("\\s+", "");
        assertTrue(flat.contains("Resp."));
        assertTrue(flat.contains("Abst."));
        assertTrue(flat.contains("Disponible"));
        verify(reportMetaFactory).buildOnRequest(eq("CSAT_KPI"),
                eq(List.of(new ExportReportMeta.Item("Alcance", CsatKpiRows.COURSE_FALLBACK))), any());
    }

    @Test
    @DisplayName("A spreadsheet keeps the full headers and never asks for a cover")
    void exportCourse_csv_asksForNoCover() {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.of("Programación IV"));

        // WHEN
        service.exportCourse(COURSE_ID, ExportFormat.CSV);

        // THEN
        verifyNoInteractions(reportMetaFactory);
    }

    @Test
    @DisplayName("The workbook has nineteen columns and stores the answers and percentages as numbers")
    void exportCourse_xlsx_hasNineteenColumnsAndNumericValues() throws IOException {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.empty());

        // WHEN
        byte[] xlsx = service.exportCourse(COURSE_ID, ExportFormat.XLSX).getContent();

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertEquals(19, sheet.getRow(0).getLastCellNum());
            assertEquals(CellType.STRING, sheet.getRow(1).getCell(0).getCellType());
            assertEquals(CellType.NUMERIC, sheet.getRow(1).getCell(2).getCellType());
            assertEquals(60.0, sheet.getRow(1).getCell(2).getNumericCellValue());
            assertEquals(15.0, sheet.getRow(1).getCell(4).getNumericCellValue());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedFormats")
    @DisplayName("No registered format shows the values of a course with a small sample or an open survey")
    void exportPlatform_hiddenCourses_neverShowTheirValues(ExportFormat format) throws IOException {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of(
                hidden("ALL", true), hidden(COURSE_ID, true), hidden(OTHER_COURSE, false)));
        when(nameResolver.courseNames(List.of(COURSE_ID, OTHER_COURSE))).thenReturn(Map.of());

        // WHEN
        String text = textOf(format, service.exportPlatform(format).getContent());

        // THEN
        for (String value : List.of("91.3", "8.7", "777", "101", "102", "103", "104", "105")) {
            assertFalse(text.contains(value), format + " leaks " + value);
        }
        // The PDF may wrap the state across lines, so only its first word is checked.
        assertTrue(text.contains("Muestra"), format + " lost the state of the course");
    }

    @Test
    @DisplayName("exportPlatform writes the consolidated first and the courses in the service order")
    void exportPlatform_rows_followTheServiceOrder() throws IOException {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of(
                available("ALL"), available(OTHER_COURSE), available(COURSE_ID)));
        when(nameResolver.courseNames(List.of(OTHER_COURSE, COURSE_ID)))
                .thenReturn(Map.of(OTHER_COURSE, "Base de Datos"));

        // WHEN
        ExportDownloadDto download = service.exportPlatform(ExportFormat.CSV);

        // THEN
        String csv = textOf(ExportFormat.CSV, download.getContent());
        int consolidated = csv.indexOf("Toda la plataforma");
        int named = csv.indexOf("Base de Datos");
        int numbered = csv.indexOf("Curso 2");
        assertTrue(consolidated >= 0 && consolidated < named && named < numbered, csv);
        assertEquals("export_csat_kpis_20261022_101500.csv", download.getFileName());
    }

    @Test
    @DisplayName("exportPlatform with only the consolidated row looks up no course name")
    void exportPlatform_onlyConsolidated_looksUpNoName() {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of(available("ALL")));

        // WHEN
        ExportDownloadDto download = service.exportPlatform(ExportFormat.CSV);

        // THEN
        assertTrue(download.getContent().length > 0);
        verifyNoInteractions(nameResolver);
    }

    @Test
    @DisplayName("A denial of the KPI service reaches the caller unchanged and no file is built")
    void exportCourse_serviceDenies_rethrowsAccessDenied() {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenThrow(new AccessDeniedException("denied"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.exportCourse(COURSE_ID, ExportFormat.PDF));
        verifyNoInteractions(nameResolver, exportAuditor);
    }

    @Test
    @DisplayName("A denial of the platform view reaches the caller unchanged")
    void exportPlatform_serviceDenies_rethrowsAccessDenied() {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenThrow(new AccessDeniedException("denied"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.exportPlatform(ExportFormat.CSV));
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("exportCourse refuses a blank course id before reading anything")
    void exportCourse_blankCourseId_throwsIllegalArgument() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> service.exportCourse("  ", ExportFormat.CSV));
        assertThrows(IllegalArgumentException.class, () -> service.exportCourse(null, ExportFormat.CSV));
        verifyNoInteractions(csatKpiService, exportAuditor);
    }

    /** Course scope is retained without copying KPI values into the audit. */
    @ParameterizedTest
    @EnumSource(ExportFormat.class)
    @DisplayName("Course export records only its metadata once before returning")
    void exportCourse_success_recordsOnce(ExportFormat format) {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.empty());
        // WHEN
        ExportDownloadDto download = service.exportCourse(COURSE_ID, format);
        // THEN
        assertTrue(download.getContent().length > 0);
        verify(exportAuditor).recordSync("CSAT", format, "es", COURSE_ID, Map.of("scope", "course"));
        verifyNoMoreInteractions(exportAuditor);
    }

    /** Platform metadata must not include the exported courses or their data. */
    @Test
    @DisplayName("Platform export records its scope without data rows")
    void exportPlatform_success_recordsOnce() {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of());
        // WHEN
        ExportDownloadDto download = service.exportPlatform(ExportFormat.CSV);
        // THEN
        assertTrue(download.getContent().length > 0);
        verify(exportAuditor).recordSync("CSAT", ExportFormat.CSV, "es", null, Map.of("scope", "platform"));
        verifyNoMoreInteractions(exportAuditor);
    }

    /** Audit storage failures prevent a course download from being returned. */
    @Test
    @DisplayName("Course audit failure propagates instead of returning bytes")
    void exportCourse_auditFails_returnsNoDownload() {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(available(COURSE_ID));
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.empty());
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(exportAuditor)
                .recordSync("CSAT", ExportFormat.CSV, "es", COURSE_ID, Map.of("scope", "course"));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.exportCourse(COURSE_ID, ExportFormat.CSV));
        // THEN
        assertEquals(failure, thrown);
    }

    /** Audit storage failures also prevent a platform download. */
    @Test
    @DisplayName("Platform audit failure propagates instead of returning bytes")
    void exportPlatform_auditFails_returnsNoDownload() {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of());
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(exportAuditor)
                .recordSync("CSAT", ExportFormat.CSV, "es", null, Map.of("scope", "platform"));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.exportPlatform(ExportFormat.CSV));
        // THEN
        assertEquals(failure, thrown);
    }

    /** Format validation happens before audit or KPI reads. */
    @Test
    @DisplayName("Missing format leaves no audit record")
    void exportPlatform_nullFormat_recordsNothing() {
        // GIVEN
        // WHEN
        assertThrows(IllegalArgumentException.class, () -> service.exportPlatform(null));
        // THEN
        verifyNoInteractions(exportAuditor, csatKpiService, nameResolver);
    }

    /** Missing tenant scope skips storage but preserves the success log. */
    @Test
    @DisplayName("Platform request without organization returns a file and keeps its log")
    void exportPlatform_platformWithoutOrganization_skipsAuditAndKeepsLog() {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of());
        ExportAuditor platformAuditor = new ExportAuditor(
                recorder, actorResolver, correlationResolver, tenantContext, new SimpleMeterRegistry());
        service = new CsatKpiExportServiceImpl(csatKpiService, nameResolver, fileWriters, clock, platformAuditor,
                reportMetaFactory);
        RequestAttributes previous = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        Logger logger = (Logger) LoggerFactory.getLogger(CsatKpiExportServiceImpl.class);
        // Other tests of the suite may raise this logger's level; pin INFO here.
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            ExportDownloadDto download = service.exportPlatform(ExportFormat.CSV);
            // THEN
            assertTrue(download.getContent().length > 0);
            verifyNoInteractions(recorder, actorResolver, correlationResolver, tenantContext);
            assertTrue(logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                    .anyMatch(message -> message.startsWith("csat_kpi_export ") && message.contains("outcome=ok")));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
            logger.setLevel(previousLevel);
            RequestContextHolder.setRequestAttributes(previous);
        }
    }

    /** Failed file generation must not produce a successful export audit. */
    @Test
    @DisplayName("File generation failure leaves no audit record")
    void exportPlatform_writerFails_recordsNothing() {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of());
        ExportFileWriter writer = mock(ExportFileWriter.class);
        when(fileWriters.writerFor(ExportFormat.CSV)).thenReturn(writer);
        IllegalStateException failure = new IllegalStateException("File generation failed");
        when(writer.write(any(ExportTable.class))).thenThrow(failure);
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.exportPlatform(ExportFormat.CSV));
        // THEN
        assertEquals(failure, thrown);
        verifyNoInteractions(exportAuditor);
    }
}
