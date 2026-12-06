package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitProgressDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitScannerDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitScannerPairingDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitScannerStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceRosterStudentDto;
import ar.edu.utn.frc.tup.p4.entities.AttendanceExitScanner;
import ar.edu.utn.frc.tup.p4.entities.AttendanceExitScannerStatus;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitProgressService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitProgressService.ExitProgress;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitScannerService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitScannerService.NewScanner;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.UUID;

/**
 * What the professor manages in an exit QR class: how the exit is going and which
 * phones can scan the passes. Access per cohort is enforced by the services.
 */
@SuppressWarnings("PMD.CommentSize")
@Controller
public class AttendanceExitApiController implements AttendanceExitApi {

    /** Permission for reading attendance data. */
    private static final String ATTENDANCE_READ = "course.attendances.read";

    /**
     * Permission for changing attendance data. Its legacy roles keep STUDENT for
     * student assistants; the per-cohort write check in the service stops every other student.
     */
    private static final String ATTENDANCE_WRITE = "course.attendance.write";

    /** Legacy role of the cohort managers. */
    private static final String GESTOR = "GESTOR";

    /** Legacy role of the professors. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Legacy role of the students, kept for student assistants. */
    private static final String STUDENT = "STUDENT";

    /** Exit progress. */
    private final AttendanceExitProgressService progressService;

    /** Enabled phones. */
    private final AttendanceExitScannerService scannerService;

    /**
     * Creates the controller.
     *
     * @param progress exit progress
     * @param scanners enabled phones
     */
    public AttendanceExitApiController(AttendanceExitProgressService progress, AttendanceExitScannerService scanners) {
        this.progressService = progress;
        this.scannerService = scanners;
    }

    /** {@inheritDoc} Counters and pending students of the exit. */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {GESTOR, PROFESSOR, STUDENT})
    public ResponseEntity<AttendanceExitProgressDto> getAttendanceExitProgress(UUID classId) {
        ExitProgress progress = progressService.progress(classId);
        return ResponseEntity.ok(new AttendanceExitProgressDto()
                .issued(progress.issued())
                .redeemed(progress.redeemed())
                .pending(progress.pending().stream()
                        .map(student -> new AttendanceRosterStudentDto()
                                .studentId(student.studentId())
                                .fullName(student.fullName())
                                .email(student.email())
                                .studentNumber(student.studentNumber()))
                        .toList()));
    }

    /** {@inheritDoc} Phones of the class with their state. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {GESTOR, PROFESSOR, STUDENT})
    public ResponseEntity<List<AttendanceExitScannerDto>> listAttendanceExitScanners(UUID classId) {
        return ResponseEntity.ok(scannerService.list(classId).stream()
                .map(state -> toDto(state.scanner(), state.status()))
                .toList());
    }

    /** {@inheritDoc} A single-use code that enables one more phone. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {GESTOR, PROFESSOR, STUDENT})
    public ResponseEntity<AttendanceExitScannerPairingDto> enableAttendanceExitScanner(UUID classId) {
        NewScanner created = scannerService.enable(classId);
        return ResponseEntity.status(HttpStatus.CREATED).body(new AttendanceExitScannerPairingDto()
                .scanner(toDto(created.scanner(), AttendanceExitScannerStatus.PENDING))
                .pairingCode(created.pairingCode())
                .expiresInSeconds(created.expiresInSeconds()));
    }

    /** {@inheritDoc} Removes a phone. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {GESTOR, PROFESSOR, STUDENT})
    public ResponseEntity<Void> revokeAttendanceExitScanner(UUID classId, UUID scannerId) {
        scannerService.revoke(classId, scannerId);
        return ResponseEntity.noContent().build();
    }

    private AttendanceExitScannerDto toDto(AttendanceExitScanner scanner, AttendanceExitScannerStatus status) {
        return new AttendanceExitScannerDto()
                .id(scanner.getId())
                .number(scanner.getNumber())
                .status(AttendanceExitScannerStatusDto.valueOf(status.name()));
    }
}
