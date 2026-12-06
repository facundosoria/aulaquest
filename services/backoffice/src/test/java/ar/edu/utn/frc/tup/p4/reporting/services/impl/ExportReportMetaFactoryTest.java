package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.configs.OrganizationSummaryProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseVerificationMode;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationNamePort;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for ExportReportMetaFactory")
class ExportReportMetaFactoryTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final String COURSE_ID = "CS-101";
    private static final OffsetDateTime GENERATED_AT = OffsetDateTime.of(2026, 10, 20, 19, 41, 0, 0, ZoneOffset.UTC);

    @Mock
    private ExportNameResolver nameResolver;

    @Mock
    private SystemSettingService systemSettingService;

    @Mock
    private OrganizationNamePort organizationNamePort;

    private static final ReportTexts ES = ReportTexts.of("es");

    private ExportReportMetaFactory factory;

    @BeforeEach
    void setUp() {
        factory = new ExportReportMetaFactory(nameResolver, systemSettingService, organizationNamePort,
                new ReportEngineProperties(), new OrganizationSummaryProperties());
    }

    private static ExportJob job(final ExportType type, final String courseId) {
        ExportJob job = new ExportJob();
        job.setId(UUID.randomUUID());
        job.setExportType(type);
        job.setCourseId(courseId);
        job.setOrganizationId(ORGANIZATION_ID);
        return job;
    }

    private static String valueOf(final ExportReportMeta meta, final String label) {
        return meta.info().stream().filter(item -> item.label().equals(label))
                .map(ExportReportMeta.Item::value).findFirst().orElse(null);
    }

    @Test
    @DisplayName("An organization summary with the courses verified carries no pending-verification note")
    void build_organizationSummaryEnforced_hasNoPendingNote() {
        // GIVEN the default mode: enforce
        // WHEN
        ExportReportMeta meta = factory.build(job(ExportType.ORGANIZATION_SUMMARY, null), GENERATED_AT, 2,
                new ExportReportMeta.Organization(null, null));

        // THEN
        assertEquals("", meta.note());
    }

    @Test
    @DisplayName("An organization summary with the verification off says the courses are not verified")
    void build_organizationSummaryVerificationOff_keepsThePendingNote() {
        // GIVEN
        OrganizationSummaryProperties off = new OrganizationSummaryProperties();
        off.setCourseVerification(CourseVerificationMode.OFF);
        ExportReportMetaFactory offFactory = new ExportReportMetaFactory(nameResolver, systemSettingService,
                organizationNamePort, new ReportEngineProperties(), off);

        // WHEN
        ExportReportMeta meta = offFactory.build(job(ExportType.ORGANIZATION_SUMMARY, null), GENERATED_AT, 2,
                new ExportReportMeta.Organization(null, null));

        // THEN
        assertEquals(ES.get("note.organization_summary"), meta.note());
    }
    @Test
    @DisplayName("build for a cohort summary gives title, description, date, total of students and course name")
    void build_cohortSummary_describesTheReportAndItsRun() {
        // GIVEN
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.of("Programación IV"));

        // WHEN
        ExportReportMeta meta = factory.build(job(ExportType.COHORT_SUMMARY, COURSE_ID), GENERATED_AT, 5,
                new ExportReportMeta.Organization("TUP", "logo"));

        // THEN
        assertEquals("Reporte de intentos y desafíos por alumno", meta.title());
        assertTrue(meta.description().contains("intentos, desafíos y nivel de riesgo"));
        assertEquals("logo", meta.organization().logoDataUrl());
        assertEquals("TUP", meta.organization().name());
        assertEquals("5", valueOf(meta, ES.get("label.total_students")));
        assertEquals("Programación IV", valueOf(meta, ES.get("label.course")));
        assertEquals("20/10/2026 16:41", valueOf(meta, ES.get("label.generated_at")));
        assertEquals("20/10/2026 16:41", meta.generatedAt());
    }

    @Test
    @DisplayName("build writes the generation date in the time zone of the report engine, not in UTC")
    void build_anyType_formatsTheDateInTheEngineZone() {
        // GIVEN: 19:41 UTC is 16:41 in America/Argentina/Cordoba (UTC-3)
        ExportJob job = job(ExportType.PARAMETERS_AUDIT, null);

        // WHEN
        ExportReportMeta meta = factory.build(job, GENERATED_AT, 1, ExportReportMeta.Organization.NONE);

        // THEN
        assertEquals("20/10/2026 16:41", meta.generatedAt());
    }

    @Test
    @DisplayName("build with an unknown course name falls back to a neutral label, never the course id")
    void build_unknownCourseName_usesTheFallbackLabel() {
        // GIVEN
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.empty());

        // WHEN
        ExportReportMeta meta = factory.build(job(ExportType.TEACHER_PANEL, COURSE_ID), GENERATED_AT, 3, ExportReportMeta.Organization.NONE);

        // THEN
        assertEquals(ES.get("course.fallback"), valueOf(meta, ES.get("label.course")));
    }

    @Test
    @DisplayName("build for students at risk counts the students at risk")
    void build_studentsAtRisk_labelsTheCountAsStudentsAtRisk() {
        // GIVEN
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.of("Programación IV"));

        // WHEN
        ExportReportMeta meta = factory.build(job(ExportType.STUDENTS_AT_RISK, COURSE_ID), GENERATED_AT, 2, ExportReportMeta.Organization.NONE);

        // THEN
        assertEquals("Reporte de alumnos en riesgo académico", meta.title());
        assertEquals("2", valueOf(meta, ES.get("label.students_at_risk")));
        assertNull(valueOf(meta, ES.get("label.total_students")));
    }

    @Test
    @DisplayName("build for a dynamic report of an organization without course says all the courses")
    void build_dynamicMetricsOfAnOrganizationWithoutCourse_saysAllTheCourses() {
        // GIVEN
        ExportJob dynamicJob = job(ExportType.DYNAMIC_METRICS, null);

        // WHEN
        ExportReportMeta meta = factory.build(dynamicJob, GENERATED_AT, 12, ExportReportMeta.Organization.NONE);

        // THEN
        assertEquals("Reporte de métricas personalizado", meta.title());
        assertEquals("12", valueOf(meta, ES.get("label.records")));
        assertEquals(ES.get("course.whole_organization"), valueOf(meta, ES.get("label.course")));
        assertEquals("Todos los cursos", valueOf(meta, ES.get("label.course")));
    }

    @Test
    @DisplayName("build for a platform-wide dynamic report without organization names the whole platform")
    void build_dynamicMetricsWithoutOrganizationNorCourse_namesTheWholePlatform() {
        // GIVEN
        ExportJob platformJob = job(ExportType.DYNAMIC_METRICS, null);
        platformJob.setOrganizationId(null);

        // WHEN
        ExportReportMeta meta = factory.build(platformJob, GENERATED_AT, 12, null);

        // THEN
        assertEquals(ES.get("course.whole_platform"), valueOf(meta, ES.get("label.course")));
    }

    @Test
    @DisplayName("build names the sheet of each report and notes the risk level only where it is shown")
    void build_eachType_namesTheSheetAndNotesTheRiskWhereItApplies() {
        // GIVEN / WHEN
        ExportReportMeta cohort = factory.build(job(ExportType.COHORT_SUMMARY, COURSE_ID), GENERATED_AT, 5, null);
        ExportReportMeta audit = factory.build(job(ExportType.PARAMETERS_AUDIT, null), GENERATED_AT, 5, null);

        // THEN
        assertEquals("Resumen del curso", cohort.sheetName());
        assertEquals(ES.get("note.risk"), cohort.note());
        assertEquals("Auditoría administrativa", audit.sheetName());
        assertEquals("", audit.note());
    }

    @Test
    @DisplayName("build writes every text around the table in the language of the job")
    void build_jobInEnglishOrPortuguese_writesTheTextsInThatLanguage() {
        // GIVEN
        when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.of("Programación IV"));
        ExportJob english = job(ExportType.COHORT_SUMMARY, COURSE_ID);
        english.setLanguage("en");
        ExportJob portuguese = job(ExportType.COHORT_SUMMARY, COURSE_ID);
        portuguese.setLanguage("pt");

        // WHEN
        ExportReportMeta en = factory.build(english, GENERATED_AT, 5, null);
        ExportReportMeta pt = factory.build(portuguese, GENERATED_AT, 5, null);

        // THEN
        assertEquals("Attempts and challenges report by student", en.title());
        assertEquals("Course summary", en.sheetName());
        assertEquals("Total students", valueLabelAt(en, 1));
        assertEquals("en", en.language());
        assertEquals("Relatório de tentativas e desafios por aluno", pt.title());
        assertEquals("Total de alunos", valueLabelAt(pt, 1));
        assertTrue(pt.note().startsWith("Nível de risco:"));
        assertEquals("pt", pt.language());
    }

    @Test
    @DisplayName("build writes Spanish when the job names no language or one that is not supported")
    void build_noLanguageOrUnsupported_writesSpanish() {
        // GIVEN
        ExportJob unsupported = job(ExportType.PARAMETERS_AUDIT, null);
        unsupported.setLanguage("fr");

        // WHEN
        ExportReportMeta byDefault = factory.build(job(ExportType.PARAMETERS_AUDIT, null), GENERATED_AT, 1, null);
        ExportReportMeta fallback = factory.build(unsupported, GENERATED_AT, 1, null);

        // THEN
        assertEquals("Auditoría administrativa", byDefault.title());
        assertEquals("es", byDefault.language());
        assertEquals("Auditoría administrativa", fallback.title());
        assertEquals("es", fallback.language());
    }

    private static String valueLabelAt(final ExportReportMeta meta, final int index) {
        return meta.info().get(index).label();
    }

    @Test
    @DisplayName("build for the parameters audit shows the records and no course nor students")
    void build_parametersAudit_hasNoCourseAndNoStudents() {
        // GIVEN / WHEN
        ExportReportMeta meta = factory.build(job(ExportType.PARAMETERS_AUDIT, null), GENERATED_AT, 40, ExportReportMeta.Organization.NONE);

        // THEN
        assertEquals("Auditoría administrativa", meta.title());
        assertEquals("40", valueOf(meta, ES.get("label.records")));
        assertNull(valueOf(meta, ES.get("label.course")));
        assertNull(valueOf(meta, ES.get("label.total_students")));
    }

    @Test
    @DisplayName("build gives every report type a title and a description")
    void build_everyType_hasTitleAndDescription() {
        // GIVEN
        lenient().when(nameResolver.courseName(COURSE_ID)).thenReturn(Optional.empty());

        // WHEN / THEN
        for (ExportType type : ExportType.values()) {
            ExportReportMeta meta = factory.build(job(type, COURSE_ID), GENERATED_AT, 1, ExportReportMeta.Organization.NONE);
            assertFalse(meta.title().isBlank(), "no title for " + type);
            assertFalse(meta.description().isBlank(), "no description for " + type);
        }
    }

    @Test
    @DisplayName("findOrganization returns the name and the logo of the organization of the job")
    void findOrganization_nameAndLogo_returnsBoth() {
        // GIVEN
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID))
                .thenReturn(Optional.of("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="));
        when(organizationNamePort.displayName(ORGANIZATION_ID))
                .thenReturn(Optional.of("Tecnológica Universitaria Provincial"));

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        assertEquals("Tecnológica Universitaria Provincial", organization.name());
        assertEquals("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", organization.logoDataUrl());
    }

    @Test
    @DisplayName("findOrganization leaves out what the organization does not have")
    void findOrganization_nothingKnown_returnsNulls() {
        // GIVEN
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.empty());

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        assertNull(organization.name());
        assertNull(organization.logoDataUrl());
    }

    @Test
    @DisplayName("findOrganization keeps the name when the logo setting cannot be read")
    void findOrganization_logoFails_keepsTheName() {
        // GIVEN
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID)).thenThrow(new IllegalStateException("down"));
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.of("TUP"));

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        assertEquals("TUP", organization.name());
        assertNull(organization.logoDataUrl());
    }

    @Test
    @DisplayName("findOrganization keeps the logo when the name cannot be read")
    void findOrganization_nameFails_keepsTheLogo() {
        // GIVEN
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID))
                .thenReturn(Optional.of("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="));
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenThrow(new IllegalStateException("down"));

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        assertNull(organization.name());
        assertEquals("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", organization.logoDataUrl());
    }

    @Test
    @DisplayName("findOrganization hands the report a PNG when the logo setting is an SVG")
    void findOrganization_svgLogo_returnsPngDataUrl() throws IOException {
        // GIVEN
        String svg = "<svg xmlns='http://www.w3.org/2000/svg' width='40' height='20'>"
                + "<rect width='40' height='20' fill='#c00'/></svg>";
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID)).thenReturn(Optional.of(
                "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8))));
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.empty());

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        String prefix = "data:image/png;base64,";
        assertTrue(organization.logoDataUrl().startsWith(prefix));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(
                Base64.getDecoder().decode(organization.logoDataUrl().substring(prefix.length()))));
        assertEquals(640, image.getWidth());
        assertEquals(2.0, (double) image.getWidth() / image.getHeight(), 0.01);
    }

    @Test
    @DisplayName("findOrganization falls back to T01 logo when SYS-07 is empty")
    void findOrganization_sys07Empty_fallsBackToT01Logo() {
        // GIVEN
        String t01Png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.of("UTN FRC"));
        when(organizationNamePort.logoDataUrl(ORGANIZATION_ID)).thenReturn(Optional.of(t01Png));

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        assertEquals("UTN FRC", organization.name());
        assertEquals(t01Png, organization.logoDataUrl());
    }

    @Test
    @DisplayName("findOrganization prefers SYS-07 over T01 logo when both exist")
    void findOrganization_sys07Present_prefersSys07OverT01Logo() {
        // GIVEN
        String sys07Png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID)).thenReturn(Optional.of(sys07Png));
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.of("UTN FRC"));

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        assertEquals(sys07Png, organization.logoDataUrl());
    }

    @Test
    @DisplayName("findOrganization keeps name when T01 fallback throws")
    void findOrganization_t01FallbackThrows_keepsNameAndDegradesLogoToNull() {
        // GIVEN
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.of("UTN FRC"));
        when(organizationNamePort.logoDataUrl(ORGANIZATION_ID)).thenThrow(new IllegalStateException("t01 error"));

        // WHEN
        ExportReportMeta.Organization organization =
                factory.findOrganization(job(ExportType.COHORT_SUMMARY, COURSE_ID));

        // THEN
        assertEquals("UTN FRC", organization.name());
        assertNull(organization.logoDataUrl());
    }

    @Test
    @DisplayName("findOrganization applies T01 logo fallback across non-summary types, corrupt SYS-07 or returns null when absent")
    void findOrganization_globalT01FallbackAndInvalidSys07_handledSafely() {
        // GIVEN
        String t01Png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.of("UTN FRC"));
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID))
                .thenReturn(Optional.of("data:image/png;base64,bm90LWEtcG5n"));
        when(organizationNamePort.logoDataUrl(ORGANIZATION_ID)).thenReturn(Optional.of(t01Png));

        // WHEN
        ExportReportMeta.Organization teacherPanelOrg =
                factory.findOrganization(job(ExportType.TEACHER_PANEL, COURSE_ID));
        when(systemSettingService.findOrganizationLogo(ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(organizationNamePort.logoDataUrl(ORGANIZATION_ID)).thenReturn(Optional.empty());
        ExportReportMeta.Organization bothAbsent =
                factory.findOrganization(job(ExportType.PARAMETERS_AUDIT, null));

        // THEN
        assertEquals(t01Png, teacherPanelOrg.logoDataUrl());
        assertNull(bothAbsent.logoDataUrl());
    }

    @Test
    @DisplayName("With its rows read, each report gets its PDF layout; the organization summary keeps its own")
    void build_withTable_decoratesEveryTypeButTheOrganizationSummary() {
        // GIVEN
        lenient().when(nameResolver.courseName(anyString())).thenReturn(Optional.of("Programación IV"));
        ExportTable students = ExportTable.of(StudentRows.headers(ES, false),
                List.of(List.of("Ana", "P4", "1", "1", "0", "1", "0", "0", "Riesgo alto", "")));
        ExportTable atRisk = ExportTable.of(StudentRows.headers(ES, true),
                List.of(List.of("Ana", "P4", "Riesgo alto", "1", "1", "0", "1", "0", "0", "")));
        ExportTable audit = ExportTable.of(ParameterAuditRows.HEADERS,
                List.of(List.of("15/11/2026 16:10", "Docente asignado", "", "", "", "", "", "")));
        ExportTable dynamic = ExportTable.of(List.of("Curso"), List.of(List.of("P4")));
        AuditHistoryFilter byCourse = AuditHistoryFilter.of(AuditQueryDto.builder().courseId(UUID.randomUUID()).build());

        // WHEN
        ExportReportMeta cohort = factory.build(job(ExportType.COHORT_SUMMARY, COURSE_ID), GENERATED_AT, students,
                ExportReportMeta.Organization.NONE, null);
        ExportReportMeta panel = factory.build(job(ExportType.TEACHER_PANEL, null), GENERATED_AT, students,
                ExportReportMeta.Organization.NONE, null);
        ExportReportMeta risk = factory.build(job(ExportType.STUDENTS_AT_RISK, COURSE_ID), GENERATED_AT, atRisk,
                ExportReportMeta.Organization.NONE, null);
        ExportReportMeta audited = factory.build(job(ExportType.PARAMETERS_AUDIT, null), GENERATED_AT, audit,
                ExportReportMeta.Organization.NONE, byCourse);
        ExportReportMeta metrics = factory.build(job(ExportType.DYNAMIC_METRICS, COURSE_ID), GENERATED_AT, dynamic,
                ExportReportMeta.Organization.NONE, null);
        ExportReportMeta ai = factory.build(job(ExportType.AI_CONSUMPTION_METRICS, null), GENERATED_AT, dynamic,
                ExportReportMeta.Organization.NONE, null);
        ExportReportMeta summary = factory.build(job(ExportType.ORGANIZATION_SUMMARY, null), GENERATED_AT, dynamic,
                ExportReportMeta.Organization.NONE, null);

        // THEN
        assertTrue(cohort.tableLayout().hiddenColumns().contains(StudentRows.COURSE_COLUMN));
        assertTrue(panel.tableLayout().hiddenColumns().isEmpty());
        assertEquals("1", risk.secondaryInfo().getFirst().value());
        assertEquals("Filtros aplicados: Programación IV · Sin las exportaciones de reportes", audited.subtitle());
        assertTrue(audited.tableLayout().hideEmptyColumns());
        assertTrue(metrics.tableLayout().readable());
        assertTrue(ai.tableLayout().readable());
        assertEquals(PdfTableLayout.CLASSIC, summary.tableLayout());
    }

    @Test
    @DisplayName("A course filter whose name cannot be read is still listed, as an unnamed course")
    void build_auditFilterCourseUnreadable_listsUnnamedCourse() {
        // GIVEN
        when(nameResolver.courseName(anyString())).thenThrow(new IllegalStateException("directory down"));
        ExportTable audit = ExportTable.of(ParameterAuditRows.HEADERS, List.of());
        AuditHistoryFilter byCourse = AuditHistoryFilter.of(AuditQueryDto.builder().courseId(UUID.randomUUID()).build());

        // WHEN
        ExportReportMeta meta = factory.build(job(ExportType.PARAMETERS_AUDIT, null), GENERATED_AT, audit,
                ExportReportMeta.Organization.NONE, byCourse);

        // THEN
        assertEquals("Filtros aplicados: Curso sin nombre · Sin las exportaciones de reportes", meta.subtitle());
    }

    @Test
    @DisplayName("A file exported on request carries the organization of the session, its title and its layout")
    void buildOnRequest_withOrganization_namesItAndKeepsTheLayout() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(organizationNamePort.displayName(ORGANIZATION_ID)).thenReturn(Optional.of("TUP"));
        PdfTableLayout layout = PdfTableLayout.readableLayout();
        try {
            // WHEN
            ExportReportMeta meta = factory.buildOnRequest("CSAT_KPI",
                    List.of(new ExportReportMeta.Item("Alcance", "Toda la plataforma")), layout);

            // THEN
            assertEquals("Indicadores de satisfacción (CSAT y NPS)", meta.title());
            assertEquals("TUP", meta.organization().name());
            assertEquals("Fecha de generación", meta.info().getFirst().label());
            assertEquals("Toda la plataforma", meta.info().get(1).value());
            assertEquals("KPIs CSAT", meta.sheetName());
            assertEquals(layout, meta.tableLayout());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("A file exported on request outside a session of an organization has no organization")
    void buildOnRequest_withoutOrganization_hasNone() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();

        // WHEN
        ExportReportMeta meta = factory.buildOnRequest("PARAMETERS_COURSE", List.of(), PdfTableLayout.CLASSIC);

        // THEN
        assertEquals("Parámetros de curso", meta.title());
        assertEquals(ExportReportMeta.Organization.NONE, meta.organization());
    }

    @Test
    @DisplayName("A file exported on request is worded in the language asked for")
    void buildOnRequest_english_isWordedInEnglish() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();

        // WHEN
        ExportReportMeta meta = factory.buildOnRequest("USERS_AUDIT", List.of(), PdfTableLayout.CLASSIC, "en");

        // THEN
        assertEquals("Users and access audit", meta.title());
        assertEquals("Generation date", meta.info().getFirst().label());
        assertEquals("en", meta.language());
    }
}
