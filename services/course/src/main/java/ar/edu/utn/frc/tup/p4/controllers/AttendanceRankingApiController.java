package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceRankingDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceRankingEntryDto;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRankingService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRankingService.Ranking;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.util.UUID;

/** Ranking of the attendance, for the staff and the students of the cohort. */
@Controller
public class AttendanceRankingApiController implements AttendanceRankingApi {

    /** Permission for reading attendance rankings. */
    private static final String RANKING_READ = "course.cohort.read";

    /** Ranking of the attendance. */
    private final AttendanceRankingService rankingService;

    /**
     * Creates the controller.
     *
     * @param ranking ranking service
     */
    public AttendanceRankingApiController(AttendanceRankingService ranking) {
        this.rankingService = ranking;
    }

    /** {@inheritDoc} Students ordered by attendance percent. */
    @Override
    @RequirePermission(value = RANKING_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceRankingDto> getAttendanceRanking(UUID courseCohortId) {
        Ranking ranking = rankingService.getRanking(courseCohortId);
        return ResponseEntity.ok(new AttendanceRankingDto()
                .classesGiven(ranking.classesGiven())
                .entries(ranking.entries().stream()
                        .map(entry -> new AttendanceRankingEntryDto()
                                .position(entry.position())
                                .studentId(entry.studentId())
                                .fullName(entry.fullName())
                                .attendancePercent(entry.attendancePercent()))
                        .toList()));
    }
}
