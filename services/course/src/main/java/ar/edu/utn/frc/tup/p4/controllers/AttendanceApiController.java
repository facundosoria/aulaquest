package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertLevelDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceLiveDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceQrTokenDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceSettingsResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateAttendanceClassRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateAttendanceStatusRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.NetworkZoneDto;
import ar.edu.utn.frc.tup.p4.dtos.ResolveAttendanceAlertRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SaveAttendanceRecordsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SaveStudentObservationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateAttendanceSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateAttendanceStatusRequestDto;
import ar.edu.utn.frc.tup.p4.mappers.AttendanceMapper;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceClassService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceClassService.RecordInput;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExportService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrClassService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrClassService.ResolveAction;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.NewStatus;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceStudentNoteService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsUpdate;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.StatusChange;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/**
 * REST controller implementing the generated Attendance API contract. Access
 * per cohort (staff roles, archived cohorts) is enforced by the services.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
@Controller
public class AttendanceApiController implements AttendanceApi {

    /** Permission for reading attendance data. */
    private static final String ATTENDANCE_READ = "course.attendances.read";

    /**
     * Permission for changing attendance data.
     * Its legacyRoles keep STUDENT for student TAs; the per-cohort write
     * check in the service is what stops every other student.
     */
    private static final String ATTENDANCE_WRITE = "course.attendance.write";

    /** Default page size when the client omits the parameter. */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Settings and statuses. */
    private final AttendanceSettingsService settingsService;

    /** Classes and records. */
    private final AttendanceClassService classService;

    /** History matrix and absence alerts. */
    private final AttendanceHistoryService historyService;

    /** Excel export of the history. */
    private final AttendanceExportService exportService;

    /** QR classes: code, close, live state and alert review. */
    private final AttendanceQrClassService qrService;

    /** General notes about the absences of a student. */
    private final AttendanceStudentNoteService noteService;

    /** Entity to DTO conversion. */
    private final AttendanceMapper mapper;

    /**
     * Creates the controller.
     *
     * @param settings settings and statuses service
     * @param classes classes and records service
     * @param history history service
     * @param export Excel export service
     * @param qr QR classes service
     * @param notes general notes about the absences of a student
     * @param attendanceMapper entity to DTO conversion
     */
    public AttendanceApiController(AttendanceSettingsService settings,
                                   AttendanceClassService classes,
                                   AttendanceHistoryService history,
                                   AttendanceExportService export,
                                   AttendanceQrClassService qr, AttendanceStudentNoteService notes,
                                   AttendanceMapper attendanceMapper) {
        this.settingsService = settings;
        this.classService = classes;
        this.historyService = history;
        this.exportService = export;
        this.qrService = qr;
        this.noteService = notes;
        this.mapper = attendanceMapper;
    }

    /** Reads the attendance settings and statuses of a cohort. */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceSettingsResponseDto> getAttendanceSettings(UUID courseCohortId) {
        return ResponseEntity.ok(mapper.toSettingsDto(settingsService.getSettings(courseCohortId)));
    }

    /** Replaces the attendance settings of a cohort. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceSettingsResponseDto> updateAttendanceSettings(
            UUID courseCohortId, UpdateAttendanceSettingsRequestDto request) {
        SettingsUpdate update = new SettingsUpdate(
                mapper.toEntity(request.getEntryMode()),
                request.getNextStudentKey(),
                mapper.toEntity(request.getAbsenceThresholdType()),
                request.getAbsenceThresholdCount(),
                request.getAbsenceThresholdPercent(),
                request.getQrStepSeconds(),
                mapper.toEntity(request.getAlertRules()));
        return ResponseEntity.ok(mapper.toSettingsDto(settingsService.updateSettings(courseCohortId, update)));
    }

    /** Adds a custom attendance status. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceStatusDto> createAttendanceStatus(
            UUID courseCohortId, CreateAttendanceStatusRequestDto request) {
        NewStatus status = new NewStatus(request.getName(), request.getLetter(),
                mapper.toEntity(request.getColor()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapper.toDto(settingsService.createStatus(courseCohortId, status)));
    }

    /** Changes an attendance status. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceStatusDto> updateAttendanceStatus(
            UUID courseCohortId, UUID statusId, UpdateAttendanceStatusRequestDto request) {
        StatusChange change = new StatusChange(request.getName(), request.getLetter(),
                mapper.toEntity(request.getColor()), request.getActive());
        return ResponseEntity.ok(mapper.toDto(settingsService.updateStatus(courseCohortId, statusId, change)));
    }

    /** Deletes an attendance status; with `force` also when records carry it. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<Void> deleteAttendanceStatus(UUID courseCohortId, UUID statusId, Boolean force) {
        settingsService.deleteStatus(courseCohortId, statusId, Boolean.TRUE.equals(force));
        return ResponseEntity.noContent().build();
    }

    /**
     * Lists the classes of a cohort with optional date filtering and pagination.
     *
     * @param courseCohortId Course Cohort identifier
     * @param date optional day to filter by
     * @param page zero-based page index
     * @param size number of items per page
     * @return 200 OK with the paginated classes
     */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceClassPageResponseDto> listAttendanceClasses(
            UUID courseCohortId, LocalDate date, Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        return ResponseEntity.ok(mapper.mapToAttendanceClassPageResponse(
                classService.list(courseCohortId, date, pageable)));
    }

    /** Creates a class. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceClassDto> createAttendanceClass(
            UUID courseCohortId, CreateAttendanceClassRequestDto request) {
        AttendanceClassDto created = mapper.toDto(classService.create(courseCohortId, request.getClassDate(),
                mapper.toEntity(request.getMethod()), request.getLabel()));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /** Reads a class with its roster. */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceClassDetailDto> getAttendanceClass(UUID classId) {
        return ResponseEntity.ok(mapper.toDto(classService.getDetail(classId)));
    }

    /** Saves attendance records in bulk. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceClassDetailDto> saveAttendanceRecords(
            UUID classId, SaveAttendanceRecordsRequestDto request) {
        List<RecordInput> inputs = request.getRecords().stream()
                .map(record -> new RecordInput(record.getStudentId(), record.getStatusId(),
                        record.getTagIds() == null ? null : new HashSet<>(record.getTagIds()),
                        record.getObservation()))
                .toList();
        return ResponseEntity.ok(mapper.toDto(classService.saveRecords(classId, inputs)));
    }

    /** Saves the general note about a student. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<Void> saveAttendanceStudentObservation(
            UUID courseCohortId, UUID studentId, SaveStudentObservationRequestDto request) {
        noteService.save(courseCohortId, studentId, request.getObservation());
        return ResponseEntity.noContent().build();
    }

    /** Builds the attendance history of a cohort. */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceHistoryResponseDto> getAttendanceHistory(UUID courseCohortId) {
        return ResponseEntity.ok(mapper.toDto(historyService.getHistory(courseCohortId)));
    }

    /** Downloads the attendance history as a CSV file. */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<Resource> exportAttendanceHistory(UUID courseCohortId) {
        byte[] content = exportService.export(courseCohortId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("attendance-" + courseCohortId + ".csv").build().toString())
                .body(new ByteArrayResource(content));
    }

    /** Closes a QR class. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceClassDto> closeAttendanceClass(UUID classId) {
        return ResponseEntity.ok(mapper.toDto(qrService.close(classId)));
    }

    /** Reopens a QR class. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceClassDto> reopenAttendanceClass(UUID classId) {
        return ResponseEntity.ok(mapper.toDto(qrService.reopen(classId)));
    }

    /** Current QR token of a class. */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceQrTokenDto> getAttendanceQrToken(UUID classId) {
        return ResponseEntity.ok(mapper.toDto(qrService.currentToken(classId)));
    }

    /** Live state of a QR class. */
    @Override
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<AttendanceLiveDto> getAttendanceLive(
            UUID classId, AttendanceAlertLevelDto level, NetworkZoneDto network) {
        return ResponseEntity.ok(mapper.toDto(qrService.live(classId, mapper.toEntity(level),
                mapper.toEntity(network))));
    }

    /** Reviews a suspicion alert. */
    @Override
    @RequirePermission(value = ATTENDANCE_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<Void> resolveAttendanceAlert(
            UUID classId, UUID alertId, ResolveAttendanceAlertRequestDto request) {
        qrService.resolve(classId, alertId, ResolveAction.valueOf(request.getAction().name()),
                request.getStudentId());
        return ResponseEntity.noContent().build();
    }
}
