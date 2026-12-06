package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CohortAttendanceTotalsDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortCountsDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.DashboardDataStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentCountsDto;
import ar.edu.utn.frc.tup.p4.dtos.GlobalCohortSummaryDto;
import ar.edu.utn.frc.tup.p4.mappers.InvitationMapper;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSummaryService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSummaryService.AttendanceTotals;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSummaryService.CohortSummary;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSummaryService.EnrollmentCounts;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSummaryService.GlobalSummary;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Counters of the cohort dashboards, with no name or date of a person. */
@Controller
public class CohortSummaryApiController implements CohortSummaryApi {

    /** Permission for counters of one cohort. */
    private static final String COHORT_SUMMARY_READ = "course.cohort-summary.read";

    /** Permission for organization-wide counters. */
    private static final String ORGANIZATION_SUMMARY_READ = "course.stats.read";

    /** Counters of the dashboards. */
    private final CohortSummaryService summaryService;

    /** Maps the invitation counters, the same as the invitations summary. */
    private final InvitationMapper invitationMapper;

    /**
     * Creates the controller.
     *
     * @param summaries counters of the dashboards
     * @param invitations maps the invitation counters
     */
    public CohortSummaryApiController(CohortSummaryService summaries, InvitationMapper invitations) {
        this.summaryService = summaries;
        this.invitationMapper = invitations;
    }

    /** {@inheritDoc} Counters of one cohort. */
    @Override
    @RequirePermission(value = COHORT_SUMMARY_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<CohortSummaryDto> getCohortSummary(UUID courseCohortId, LocalDate from, LocalDate to) {
        CohortSummary summary = summaryService.summarize(courseCohortId, from, to);
        AttendanceTotals attendance = summary.attendance();
        return ResponseEntity.ok(new CohortSummaryDto()
                .cohortId(summary.cohortId())
                .cohortStatus(CohortStatusDto.fromValue(summary.cohortStatus().name()))
                .status(DashboardDataStatusDto.fromValue(summary.status().name()))
                .enrollments(enrollments(summary.enrollments()))
                .invitations(invitationMapper.mapToSummary(summary.invitations()))
                .groups(Math.toIntExact(summary.groups()))
                .professors(Math.toIntExact(summary.professors()))
                .attendance(new CohortAttendanceTotalsDto()
                        .status(DashboardDataStatusDto.fromValue(attendance.status().name()))
                        .classesGiven(attendance.classesGiven())
                        .averagePercent(attendance.averagePercent())
                        .flaggedStudents(attendance.flaggedStudents())
                        .minimumPercent(attendance.minimumPercent())
                        .maxAbsences(attendance.maxAbsences())
                        .takenToday(attendance.takenToday()))
                .from(from)
                .to(to)
                .lastConnectionBuckets(null)
                .generatedAt(utc(summary.generatedAt())));
    }

    /** {@inheritDoc} */
    @Override
    @RequirePermission(value = ORGANIZATION_SUMMARY_READ, legacyRoles = {"ADMIN", "GESTOR"})
    public ResponseEntity<GlobalCohortSummaryDto> getGlobalCohortSummary() {
        GlobalSummary summary = summaryService.summarizeAll();
        return ResponseEntity.ok(new GlobalCohortSummaryDto()
                .status(DashboardDataStatusDto.fromValue(summary.status().name()))
                .cohorts(new CohortCountsDto()
                        .total(Math.toIntExact(summary.cohortsTotal()))
                        .byStatus(byName(summary.cohortsByStatus())))
                .enrollments(enrollments(summary.enrollments()))
                .professors(Math.toIntExact(summary.professors()))
                .generatedAt(utc(summary.generatedAt())));
    }

    private static EnrollmentCountsDto enrollments(EnrollmentCounts counts) {
        return new EnrollmentCountsDto()
                .total(Math.toIntExact(counts.total()))
                .byStatus(byName(counts.byStatus()))
                .withdrawn(Math.toIntExact(counts.withdrawn()));
    }

    private static Map<String, Integer> byName(Map<? extends Enum<?>, Long> counts) {
        Map<String, Integer> named = new LinkedHashMap<>();
        counts.forEach((status, count) -> named.put(status.name(), Math.toIntExact(count)));
        return named;
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
