package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrganizationSummaryRowsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 7);
    private static final LocalDate FROM = LocalDate.of(2026, 10, 8);
    private static final LocalDate TO = LocalDate.of(2026, 11, 7);

    @Test
    @DisplayName("select_keepsCoursesStartingOrEndingInside_dropsTheRest")
    void select_keepsCoursesStartingOrEndingInside_dropsTheRest() {
        final CourseSummaryItemDto startsInside = course("a", LocalDate.of(2026, 10, 20), LocalDate.of(2026, 12, 1));
        final CourseSummaryItemDto endsInside = course("b", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 10, 8));
        final CourseSummaryItemDto outside = course("c", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 9, 30));

        final List<CourseSummaryItemDto> selected = OrganizationSummaryRows.select(filters(startsInside, endsInside, outside));

        assertEquals(List.of("a", "b"), selected.stream().map(CourseSummaryItemDto::getId).toList());
    }

    @Test
    @DisplayName("select_sortsByLatestStartFirst")
    void select_sortsByLatestStartFirst() {
        final CourseSummaryItemDto older = course("old", LocalDate.of(2026, 10, 9), null);
        final CourseSummaryItemDto newer = course("new", LocalDate.of(2026, 10, 30), null);

        final List<CourseSummaryItemDto> selected = OrganizationSummaryRows.select(filters(older, newer));

        assertEquals(List.of("new", "old"), selected.stream().map(CourseSummaryItemDto::getId).toList());
    }

    @Test
    @DisplayName("validate_acceptsPeriodOfExactly366Days")
    void validate_acceptsPeriodOfExactly366Days() {
        final OrganizationSummaryFiltersDto filters = filters(course("a", FROM, null));
        filters.setFrom(TO.minusDays(365));
        filters.setTo(TO);

        OrganizationSummaryRows.validate(filters, TODAY);
    }

    @Test
    @DisplayName("validate_rejectsPeriodOver366Days")
    void validate_rejectsPeriodOver366Days() {
        final OrganizationSummaryFiltersDto filters = filters(course("a", FROM, null));
        filters.setFrom(TO.minusDays(366));
        filters.setTo(TO);

        assertThrows(ResponseStatusException.class, () -> OrganizationSummaryRows.validate(filters, TODAY));
    }

    @Test
    @DisplayName("validate_rejectsInvertedPeriod")
    void validate_rejectsInvertedPeriod() {
        final OrganizationSummaryFiltersDto filters = filters(course("a", FROM, null));
        filters.setFrom(TO);
        filters.setTo(FROM);

        assertThrows(ResponseStatusException.class, () -> OrganizationSummaryRows.validate(filters, TODAY));
    }

    @Test
    @DisplayName("validate_rejectsFuturePeriodEnd")
    void validate_rejectsFuturePeriodEnd() {
        final OrganizationSummaryFiltersDto filters = filters(course("a", FROM, null));
        filters.setTo(TODAY.plusDays(1));

        assertThrows(ResponseStatusException.class, () -> OrganizationSummaryRows.validate(filters, TODAY));
    }

    @Test
    @DisplayName("validate_rejectsMoreThan200Courses")
    void validate_rejectsMoreThan200Courses() {
        final List<CourseSummaryItemDto> courses = new ArrayList<>();
        for (int index = 0; index <= OrganizationSummaryFiltersDto.MAX_COURSES; index++) {
            courses.add(course("id-" + index, FROM, null));
        }
        final OrganizationSummaryFiltersDto filters = OrganizationSummaryFiltersDto.builder()
                .from(FROM).to(TO).courses(courses).build();

        assertThrows(ResponseStatusException.class, () -> OrganizationSummaryRows.validate(filters, TODAY));
    }

    @Test
    @DisplayName("HEADERS exposes the ten operational Day-0/Day-1 columns in Spanish")
    void headers_matchApprovedTenColumns() {
        assertEquals(List.of(
                "Materia", "Cohorte", "Estado", "Cursado", "Modalidad",
                "Visibilidad", "Inscripción", "Inscriptos / Cupo", "IA / Calib.", "Org. Git"),
                OrganizationSummaryRows.HEADERS);
    }

    @Test
    @DisplayName("toRows formats dates, operational metadata and Spanish labels across ten columns")
    void toRows_formatsDatesAndStatusInSpanish() {
        final CourseSummaryItemDto active = CourseSummaryItemDto.builder()
                .id("a")
                .name("Programación IV - A")
                .subjectName("Programación IV")
                .cohortLabel("2026-P4-A")
                .status("ACTIVE")
                .startDate(LocalDate.of(2026, 3, 10))
                .endDate(LocalDate.of(2026, 12, 15))
                .modality("HYBRID")
                .visibility("PUBLIC")
                .enrollmentStartDate(LocalDate.of(2026, 10, 1))
                .enrollmentDeadline(LocalDate.of(2026, 11, 20))
                .enrolledStudents(24)
                .maxStudents(40)
                .aiEnabled(Boolean.TRUE)
                .calibrationStatus("APPROVED")
                .gitOrganization("utn-p4-2w2")
                .build();

        final List<List<String>> rows = OrganizationSummaryRows.toRows(List.of(active), TODAY);

        assertEquals(List.of(
                "Programación IV",
                "2026-P4-A",
                "Activo",
                "10/03/2026 - 15/12/2026",
                "Híbrida",
                "Pública",
                "Abierta (hasta 20/11)",
                "24 / 40 (60%)",
                "Activa · Calibrada",
                "utn-p4-2w2"),
                rows.get(0));
    }

    @Test
    @DisplayName("toRows handles Day-0 zero students, uncalibrated AI, closed/upcoming windows and legacy fallback")
    void toRows_dayZeroAndFallbackVariants_formatCleanly() {
        final CourseSummaryItemDto dayZero = CourseSummaryItemDto.builder()
                .id("b")
                .name("Redes de Información")
                .status("DRAFT")
                .startDate(LocalDate.of(2026, 12, 1))
                .endDate(LocalDate.of(2027, 4, 15))
                .modality("VIRTUAL")
                .visibility("INVITE_ONLY")
                .enrollmentStartDate(LocalDate.of(2026, 11, 20))
                .enrollmentDeadline(LocalDate.of(2026, 11, 30))
                .enrolledStudents(0)
                .maxStudents(50)
                .aiEnabled(Boolean.TRUE)
                .calibrationStatus("PENDING")
                .build();
        final CourseSummaryItemDto noAi = CourseSummaryItemDto.builder()
                .id("c")
                .name("Sistemas Operativos")
                .cohort("3K2")
                .status("ARCHIVED")
                .modality("IN_PERSON")
                .visibility("PRIVATE")
                .enrollmentDeadline(LocalDate.of(2026, 10, 15))
                .enrolledStudents(18)
                .aiEnabled(Boolean.FALSE)
                .build();

        final List<List<String>> rows = OrganizationSummaryRows.toRows(List.of(dayZero, noAi), TODAY);

        assertEquals(List.of(
                "Redes de Información", "—", "Borrador", "01/12/2026 - 15/04/2027",
                "Virtual", "Por invitación", "Abre 20/11/2026", "0 / 50 (0%)",
                "Activa · Pendiente", "—"), rows.get(0));
        assertEquals(List.of(
                "Sistemas Operativos", "3K2", "Archivado", "—",
                "Presencial", "Privada", "Cerrada (15/10)", "18 / Sin cupo",
                "Desactivada", "—"), rows.get(1));
    }

    @Test
    @DisplayName("headers and toRows localize headers, cells and dates across es, en and pt")
    void headersAndToRows_esEnPt_localizeLabelsAndDateFormats() {
        // GIVEN
        final CourseSummaryItemDto course = CourseSummaryItemDto.builder()
                .id("c-i18n")
                .subjectName("Algorithms")
                .cohortLabel("2W1")
                .status("ACTIVE")
                .startDate(LocalDate.of(2026, 3, 10))
                .endDate(LocalDate.of(2026, 12, 15))
                .modality("HYBRID")
                .visibility("PUBLIC")
                .enrollmentStartDate(LocalDate.of(2026, 2, 1))
                .enrollmentDeadline(LocalDate.of(2026, 11, 20))
                .maxStudents(40)
                .aiEnabled(Boolean.TRUE)
                .calibrationStatus("APPROVED")
                .gitOrganization("utn-frc")
                .build();

        // WHEN
        final List<String> spanishHeaders = OrganizationSummaryRows.localizedHeaders(ReportTexts.of("es"));
        final List<String> englishHeaders = OrganizationSummaryRows.localizedHeaders(ReportTexts.of("en"));
        final List<String> portugueseHeaders = OrganizationSummaryRows.localizedHeaders(ReportTexts.of("pt"));
        final List<String> englishRow = OrganizationSummaryRows.toRows(
                List.of(course), TODAY, ReportTexts.of("en")).get(0);
        final List<String> portugueseRow = OrganizationSummaryRows.toRows(
                List.of(course), TODAY, ReportTexts.of("pt")).get(0);

        // THEN
        assertEquals(OrganizationSummaryRows.HEADERS, spanishHeaders);
        assertEquals("Enrolled / Quota", englishHeaders.get(7));
        assertEquals("Inscritos / Vagas", portugueseHeaders.get(7));
        assertEquals(List.of(
                "Algorithms", "2W1", "Active", "03/10/2026 - 12/15/2026",
                "Hybrid", "Public", "Open (until 11/20)", "— / 40",
                "Active · Calibrated", "utn-frc"), englishRow);
        assertEquals(List.of(
                "Algorithms", "2W1", "Ativo", "10/03/2026 - 15/12/2026",
                "Híbrida", "Pública", "Aberta (até 20/11)", "— / 40",
                "Ativa · Calibrada", "utn-frc"), portugueseRow);
    }

    private static OrganizationSummaryFiltersDto filters(final CourseSummaryItemDto... courses) {
        return OrganizationSummaryFiltersDto.builder().from(FROM).to(TO).courses(List.of(courses)).build();
    }

    private static CourseSummaryItemDto course(final String id, final LocalDate start, final LocalDate end) {
        return CourseSummaryItemDto.builder().id(id).name("Curso " + id).cohort("C-" + id).status("ACTIVE")
                .startDate(start).endDate(end).build();
    }
}
