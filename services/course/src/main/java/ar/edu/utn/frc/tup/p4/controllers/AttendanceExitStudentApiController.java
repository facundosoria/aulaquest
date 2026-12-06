package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitPassDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitPassService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitPassService.StudentPass;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.util.UUID;

/** The exit pass of the logged-in student in an exit QR class. */
@Controller
public class AttendanceExitStudentApiController implements AttendanceExitStudentApi {

    /** Permission for a student to access their own attendance. */
    private static final String ATTENDANCE_SELF = "course.attendance.self";

    /** Student side of an exit class. */
    private final AttendanceExitPassService passService;

    /** Authenticated user supplier. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * Creates the controller.
     *
     * @param passes student side of an exit class
     * @param userProvider authenticated user supplier
     */
    public AttendanceExitStudentApiController(AttendanceExitPassService passes, CurrentUserProvider userProvider) {
        this.passService = passes;
        this.currentUserProvider = userProvider;
    }

    /** {@inheritDoc} Creates the pass of the student or returns the one they have. */
    @Override
    @RequirePermission(value = ATTENDANCE_SELF, legacyRoles = {"STUDENT"})
    public ResponseEntity<AttendanceExitPassDto> issueAttendanceExitPass(UUID classId) {
        return ResponseEntity.ok(toDto(passService.issue(classId, currentUserProvider.getUserId())));
    }

    /** {@inheritDoc} The pass the student already has. */
    @Override
    @RequirePermission(value = ATTENDANCE_SELF, legacyRoles = {"STUDENT"})
    public ResponseEntity<AttendanceExitPassDto> getAttendanceExitPass(UUID classId) {
        return ResponseEntity.ok(toDto(passService.current(classId, currentUserProvider.getUserId())));
    }

    private AttendanceExitPassDto toDto(StudentPass pass) {
        return new AttendanceExitPassDto()
                .classId(pass.session().getId())
                .classDate(pass.session().getClassDate())
                .label(pass.session().getLabel())
                .classStatus(AttendanceClassStatusDto.valueOf(pass.session().getStatus().name()))
                .pass(pass.token())
                .registered(pass.registered());
    }
}
