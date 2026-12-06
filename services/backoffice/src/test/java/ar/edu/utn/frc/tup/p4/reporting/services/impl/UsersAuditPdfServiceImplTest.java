package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/** Prints the users and access history the audit screen shows. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Users and access history PDF")
class UsersAuditPdfServiceImplTest {

    /** A person identifier that must never reach the file. */
    private static final String ID = "10000000-0000-4000-8000-000000000001";

    /** Builds the cover. */
    @Mock
    private ExportReportMetaFactory reportMetaFactory;

    /** Records the export. */
    @Mock
    private ExportAuditor exportAuditor;

    /** Service under test. */
    private UsersAuditPdfServiceImpl service;

    @BeforeEach
    void setUp() {
        ExportFileWriters writers = new ExportFileWriters(List.of(new PdfFileWriter(new PdfStreamGeneratorImpl())));
        Clock clock = Clock.fixed(Instant.parse("2026-11-17T15:45:00Z"), ZoneOffset.UTC);
        service = new UsersAuditPdfServiceImpl(writers, reportMetaFactory, exportAuditor, clock);
    }

    @Test
    @DisplayName("Prints the rows under their headers, with the cover, and records the export")
    void export_rows_printsCoverAndTable() throws IOException, NoSuchAlgorithmException {
        // GIVEN
        ArgumentCaptor<List<ExportReportMeta.Item>> facts = factsCaptor();
        when(reportMetaFactory.buildOnRequest(eq("USERS_AUDIT"), facts.capture(), any(PdfTableLayout.class),
                eq("es"))).thenAnswer(call -> new ExportReportMeta("Auditoría de usuarios y accesos", "",
                        null, "17/11/2026 12:45", call.getArgument(1))
                .withTableLayout(call.getArgument(2)));
        UsersAuditPdfRequestDto request = UsersAuditPdfRequestDto.builder()
                .period("Últimos 7 días").filters("Módulo: Cuentas")
                .rows(Arrays.asList(row("Agustín Sánchez", "Cuenta " + ID), null)).build();

        // WHEN
        ExportDownloadDto download = service.export(request);

        // THEN
        assertThat(download.getFileName()).isEqualTo("auditoria_usuarios_accesos_20261117_154500.pdf");
        assertThat(download.getContentType()).isEqualTo("application/pdf");
        String text = textOf(download.getContent()).replaceAll("\\s+", " ");
        assertThat(text).contains("Auditoría de usuarios y accesos", "Fecha y hora", "Responsable",
                "Registro afectado", "Agustín Sánchez", "Cuenta [id]", "Filtros aplicados: Módulo: Cuentas");
        assertThat(text).doesNotContain(ID);
        // The cover says the rows come from the screen, not from a read of the Backoffice
        assertThat(facts.getValue()).containsExactly(new ExportReportMeta.Item("Período", "Últimos 7 días"),
                new ExportReportMeta.Item("Registros", "1"),
                new ExportReportMeta.Item("Origen",
                        "Filas de la vista en pantalla; el Backoffice no verificó su contenido"));
        // The record keeps the scope and a fingerprint of what was printed, never the rows
        ArgumentCaptor<Map<String, Object>> details = detailsCaptor();
        verify(exportAuditor).recordSync(eq("USERS_AUDIT"), eq(ExportFormat.PDF), eq("es"), isNull(),
                details.capture());
        assertThat(details.getValue()).containsEntry("rows", 1)
                .containsEntry("period", "Últimos 7 días").containsEntry("filters", "Módulo: Cuentas")
                .containsKey("sha256").doesNotContainValue("Agustín Sánchez");
        // The fingerprint is of the file the person downloads: hashing it again gives the record
        assertThat(details.getValue().get("sha256"))
                .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(download.getContent())));
    }

    @Test
    @DisplayName("Rows whose texts hold tabs and line breaks print different files with different fingerprints")
    void export_ambiguousTexts_giveDifferentFingerprints() throws IOException, NoSuchAlgorithmException {
        // GIVEN two sets of rows that a text join would confuse: a tab inside a cell or between two
        when(reportMetaFactory.buildOnRequest(eq("USERS_AUDIT"), any(), any(PdfTableLayout.class), eq("es")))
                .thenReturn(new ExportReportMeta("Auditoría de usuarios y accesos", "", null, "", List.of()));
        UsersAuditPdfRequestDto inside = UsersAuditPdfRequestDto.builder()
                .rows(List.of(row("Ana\tBeto", "Cuenta"))).build();
        UsersAuditPdfRequestDto apart = UsersAuditPdfRequestDto.builder()
                .rows(List.of(row("Ana", "Beto\tCuenta"))).build();

        // WHEN
        ExportDownloadDto first = service.export(inside);
        ExportDownloadDto second = service.export(apart);

        // THEN: each record keeps the fingerprint of its own file, and they differ
        ArgumentCaptor<Map<String, Object>> details = detailsCaptor();
        verify(exportAuditor, times(2)).recordSync(eq("USERS_AUDIT"), eq(ExportFormat.PDF), eq("es"), isNull(),
                details.capture());
        assertThat(details.getAllValues().get(0).get("sha256"))
                .isEqualTo(UsersAuditPdfServiceImpl.fingerprint(first.getContent()))
                .isNotEqualTo(details.getAllValues().get(1).get("sha256"));
        assertThat(details.getAllValues().get(1).get("sha256"))
                .isEqualTo(UsersAuditPdfServiceImpl.fingerprint(second.getContent()));
    }

    @Test
    @DisplayName("A language with a region is printed in that language")
    void export_languageWithRegion_isPrintedInThatLanguage() {
        // GIVEN
        when(reportMetaFactory.buildOnRequest(eq("USERS_AUDIT"), any(), any(PdfTableLayout.class), eq("en")))
                .thenReturn(new ExportReportMeta("Users and access audit", "", null, "", List.of()));
        UsersAuditPdfRequestDto request = UsersAuditPdfRequestDto.builder().language("en-US").rows(List.of()).build();

        // WHEN
        service.export(request);

        // THEN
        verify(exportAuditor).recordSync(eq("USERS_AUDIT"), eq(ExportFormat.PDF), eq("en"), isNull(), any());
    }

    @Test
    @DisplayName("Without period nor filters the cover only counts the rows, in the language asked")
    void export_noPeriodNorFilters_countsRowsInTheLanguage() {
        // GIVEN
        ArgumentCaptor<List<ExportReportMeta.Item>> facts = factsCaptor();
        when(reportMetaFactory.buildOnRequest(eq("USERS_AUDIT"), facts.capture(), any(PdfTableLayout.class),
                eq("en"))).thenReturn(new ExportReportMeta("Users and access audit", "", null, "", List.of()));
        UsersAuditPdfRequestDto request = UsersAuditPdfRequestDto.builder().language("EN").period(" ")
                .rows(List.of()).build();

        // WHEN
        service.export(request);

        // THEN
        assertThat(facts.getValue()).containsExactly(new ExportReportMeta.Item("Records", "0"),
                new ExportReportMeta.Item("Source",
                        "Rows of the on-screen view; the Backoffice did not verify their content"));
        assertThat(UsersAuditPdfServiceImpl.headers(ReportTexts.of("pt"))).hasSize(6)
                .contains("Registro afetado");
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, Object>> detailsCaptor() {
        return ArgumentCaptor.forClass((Class<Map<String, Object>>) (Class<?>) Map.class);
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<ExportReportMeta.Item>> factsCaptor() {
        return ArgumentCaptor.forClass((Class<List<ExportReportMeta.Item>>) (Class<?>) List.class);
    }

    private static UsersAuditPdfRowDto row(final String actor, final String subject) {
        return UsersAuditPdfRowDto.builder().changedAt("17/11/26 12:25").actor(actor)
                .action("Actualización de estado: Activo").kind("Cuentas").subject(subject)
                .changes("Estado: Pendiente → Activo").build();
    }

    private static String textOf(final byte[] pdf) throws IOException {
        try (PdfReader reader = new PdfReader(pdf)) {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        }
    }
}
