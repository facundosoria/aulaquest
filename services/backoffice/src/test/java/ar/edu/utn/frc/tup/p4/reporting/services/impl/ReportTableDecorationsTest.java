package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout.CellTone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Tests what each report adds around its table once its rows are known. */
@Tag("unit")
@DisplayName("Report table decorations")
class ReportTableDecorationsTest {

    /** Texts of a Spanish report. */
    private static final ReportTexts SPANISH = ReportTexts.of("es");

    /** Zone of the report engine. */
    private static final ZoneId ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");

    @Test
    @DisplayName("A student report of one course hides the course, aligns numbers and counts each risk")
    void students_singleCourse_hidesCourseAndCountsRisks() {
        // GIVEN
        ExportTable table = ExportTable.of(StudentRows.headers(SPANISH, false), List.of(
                student("Riesgo alto"), student("Riesgo bajo"), student("Riesgo bajo")));

        // WHEN
        ExportReportMeta meta = ReportTableDecorations.students(base(), table, SPANISH, false, true);

        // THEN
        PdfTableLayout layout = meta.tableLayout();
        assertThat(layout.readable()).isTrue();
        assertThat(layout.hiddenColumns()).containsExactly(StudentRows.COURSE_COLUMN);
        assertThat(layout.numericColumns()).containsExactlyInAnyOrder(2, 3, 4, 5, 6, 7);
        assertThat(layout.columnWeights()).hasSize(10);
        assertThat(layout.tones()).containsEntry("Riesgo alto", CellTone.DANGER)
                .containsEntry("Riesgo medio", CellTone.WARNING).containsEntry("Riesgo bajo", CellTone.POSITIVE);
        assertThat(meta.secondaryInfo()).containsExactly(new ExportReportMeta.Item("Riesgo alto", "1"),
                new ExportReportMeta.Item("Riesgo bajo", "2"));
    }

    @Test
    @DisplayName("The students at risk report of several courses keeps the course and reads the risk third")
    void students_atRiskOfSeveralCourses_keepsCourse() {
        // GIVEN
        ExportTable table = ExportTable.of(StudentRows.headers(SPANISH, true), List.of(
                List.of("Ana", "Curso", "Riesgo medio", "1", "1", "0", "1", "0", "0", "")));

        // WHEN
        ExportReportMeta meta = ReportTableDecorations.students(base(), table, SPANISH, true, false);

        // THEN
        assertThat(meta.tableLayout().hiddenColumns()).isEmpty();
        assertThat(meta.tableLayout().numericColumns()).containsExactlyInAnyOrder(3, 4, 5, 6, 7, 8);
        assertThat(meta.secondaryInfo()).containsExactly(new ExportReportMeta.Item("Riesgo medio", "1"));
    }

    @Test
    @DisplayName("The audit cover tells the period, the zone, the filters and the events with most rows")
    void audit_withFilters_describesPeriodZoneFiltersAndEvents() {
        // GIVEN
        AuditHistoryFilter filter = AuditHistoryFilter.of(AuditQueryDto.builder()
                .eventType(List.of("PROFESSOR_ASSIGNED")).entityType(List.of("COURSE_COHORT"))
                .courseId(UUID.randomUUID()).resource("PAR-12").q("vidas")
                .from(Instant.parse("2026-11-09T03:00:00Z")).to(Instant.parse("2026-11-17T03:00:00Z")).build());
        ExportTable table = ExportTable.of(ParameterAuditRows.HEADERS, List.of(
                event("A"), event("A"), event("A"), event("B"), event("B"), event("C"), event("D"), event("E"),
                List.of("x")));

        // WHEN
        ExportReportMeta meta = ReportTableDecorations.audit(base(), table, SPANISH, filter, ARGENTINA,
                "Programación III");

        // THEN
        assertThat(meta.info()).contains(new ExportReportMeta.Item("Período", "09/11/2026 al 17/11/2026"));
        assertThat(meta.info().getLast().label()).isEqualTo("Zona horaria");
        assertThat(meta.info().getLast().value()).startsWith("Hora").endsWith("(UTC-03:00)");
        assertThat(meta.subtitle()).isEqualTo("Filtros aplicados: Docente asignado, Comisión de curso, "
                + "Programación III, PAR-12, “vidas” · Sin las exportaciones de reportes");
        assertThat(meta.secondaryInfo()).containsExactly(new ExportReportMeta.Item("A", "3"),
                new ExportReportMeta.Item("B", "2"), new ExportReportMeta.Item("C", "1"),
                new ExportReportMeta.Item("Otros eventos", "2"));
        PdfTableLayout layout = meta.tableLayout();
        assertThat(layout.hideEmptyColumns()).isTrue();
        assertThat(layout.repeatCountColumn()).isEqualTo(ParameterAuditRows.EVENT_COLUMN);
        assertThat(layout.columnWeights()).hasSize(ParameterAuditRows.HEADERS.size());
    }

    @Test
    @DisplayName("Without filters the audit covers the whole history, and an open period says where it starts or ends")
    void audit_periods_areWorded() {
        // GIVEN
        ExportTable table = ExportTable.of(ParameterAuditRows.HEADERS, List.of(event("A"), event("B"),
                event("C"), event("D")));
        AuditHistoryFilter from = AuditHistoryFilter.of(null, null, null, Instant.parse("2026-11-09T03:00:00Z"), null);
        AuditHistoryFilter until = AuditHistoryFilter.of(null, null, null, null, Instant.parse("2026-11-17T03:00:00Z"));
        AuditHistoryFilter course = AuditHistoryFilter.of(AuditQueryDto.builder().courseId(UUID.randomUUID()).build());

        // WHEN
        ExportReportMeta all = ReportTableDecorations.audit(base(), table, SPANISH, null, ZoneOffset.UTC, null);
        ExportReportMeta since = ReportTableDecorations.audit(base(), table, SPANISH, from, ARGENTINA, null);
        ExportReportMeta upTo = ReportTableDecorations.audit(base(), table, SPANISH, until, ARGENTINA, null);
        ExportReportMeta unnamed = ReportTableDecorations.audit(base(), table, SPANISH, course, ARGENTINA, null);

        // THEN
        assertThat(all.info()).contains(new ExportReportMeta.Item("Período", "Todo el historial"));
        assertThat(all.info().getLast().value()).endsWith("(UTC)");
        // The exports of reports are left out even without filters, and the cover says so
        assertThat(all.subtitle()).isEqualTo("Sin las exportaciones de reportes");
        assertThat(all.secondaryInfo()).hasSize(4);
        assertThat(since.info()).contains(new ExportReportMeta.Item("Período", "Desde el 09/11/2026"));
        assertThat(upTo.info()).contains(new ExportReportMeta.Item("Período", "Hasta el 17/11/2026"));
        assertThat(unnamed.subtitle())
                .isEqualTo("Filtros aplicados: Curso sin nombre · Sin las exportaciones de reportes");
    }

    @Test
    @DisplayName("A filter by person in charge is declared, and asking for exports keeps them")
    void audit_actorAndExports_areDeclared() {
        // GIVEN
        ExportTable table = ExportTable.of(ParameterAuditRows.HEADERS, List.of(event("A")));
        AuditHistoryFilter byActor = AuditHistoryFilter.of("PAR-01", "10000000-0000-4000-8000-000000000001",
                null, null, null);
        AuditHistoryFilter exports = AuditHistoryFilter.of(null, null, List.of("REPORT_EXPORTED"), null, null);

        // WHEN
        ExportReportMeta actor = ReportTableDecorations.audit(base(), table, SPANISH, byActor, ARGENTINA, null);
        ExportReportMeta asked = ReportTableDecorations.audit(base(), table, SPANISH, exports, ARGENTINA, null);

        // THEN: a person is declared without the id; exports asked for are not said to be left out
        assertThat(actor.subtitle()).isEqualTo("Filtros aplicados: PAR-01, Un responsable elegido · "
                + "Sin las exportaciones de reportes");
        assertThat(actor.subtitle()).doesNotContain("10000000");
        assertThat(asked.subtitle()).isEqualTo("Filtros aplicados: Exportación de reporte");
    }

    @Test
    @DisplayName("A report shaped by its definition aligns the numbers it declares")
    void generic_alignsDeclaredNumbers() {
        // GIVEN
        ExportTable table = new ExportTable(List.of("Curso", "Intentos"), List.of(List.of("P3", "4")), Set.of(1));

        // WHEN
        ExportReportMeta meta = ReportTableDecorations.generic(base(), table);

        // THEN
        assertThat(meta.tableLayout().readable()).isTrue();
        assertThat(meta.tableLayout().numericColumns()).containsExactly(1);
    }

    private static ExportReportMeta base() {
        return new ExportReportMeta("Reporte", "", null, "17/11/2026 10:00",
                List.of(new ExportReportMeta.Item("Fecha de generación", "17/11/2026 10:00")));
    }

    private static List<String> student(final String risk) {
        return List.of("Ana", "Curso", "1", "1", "0", "1", "0", "0", risk, "");
    }

    private static List<String> event(final String name) {
        return List.of("15/11/2026 16:10", name, "Tipo", "Recurso", "", "Valor", "", "Ana");
    }
}
