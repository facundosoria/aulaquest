package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.multipart.MultipartFile;

import ar.edu.utn.frc.tup.p4.dtos.AddStudentRosterEntryRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterEntryDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterUploadSummaryDto;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterCsvStructureValidator;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterEntryService;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterProcessingService;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentTemplateService;

/**
 * Implementation of the generated Student Templates API contract.
 */
@Controller
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class StudentTemplatesApiController implements StudentTemplatesApi {

    /** Catalogue permission course.enrollments.read. */
    private static final String ENROLLMENT_READ = "course.enrollments.read";
    /**
     * Catalogue permission course.enrollment.write.
     * Its legacyRoles keep STUDENT for student TAs; the per-cohort write
     * check in the service is what stops every other student.
     */
    private static final String ENROLLMENT_WRITE = "course.enrollment.write";

    /** Template download content type. */
    private static final MediaType TEXT_CSV_UTF8 =
            new MediaType("text", "csv", StandardCharsets.UTF_8);

    /** Template file name pattern. */
    private static final String FILE_NAME_PATTERN =
            "attachment; filename=\"student-template-%s.csv\"";

    /** Roster file name pattern. */
    private static final String ROSTER_FILE_NAME_PATTERN =
            "attachment; filename=\"student-roster-%s.csv\"";

    /** Students template business operations. */
    private final StudentTemplateService studentTemplateService;

    /** Students template CSV processing. */
    private final StudentRosterProcessingService studentRosterProcessingService;

    /** Students template CSV structure validation. */
    private final StudentRosterCsvStructureValidator structureValidator;

    /** Adds one email to the roster. */
    private final StudentRosterEntryService studentRosterEntryService;

    /**
     * Creates the controller.
     * @param templates Students template business operations
     * @param processing Students template CSV processing
     * @param validator Students template CSV structure validation
     * @param entryService adds one email to the roster
     */
    public StudentTemplatesApiController(StudentTemplateService templates,
                                         StudentRosterProcessingService processing,
                                         StudentRosterCsvStructureValidator validator,
                                         StudentRosterEntryService entryService) {
        this.studentTemplateService = templates;
        this.studentRosterProcessingService = processing;
        this.structureValidator = validator;
        this.studentRosterEntryService = entryService;
    }

    /** This implementation delegates the students listing to the service layer. */
    @Override
    @RequirePermission(value = ENROLLMENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<StudentRosterPageResponseDto> listCourseCohortStudents(
            UUID courseCohortId, Integer page, Integer size, String search,
            InvitationStatusDto invitationStatus) {
        Pageable pageable = PageRequest.of(page, size, Sort.unsorted());
        return ResponseEntity.ok(
                studentTemplateService.listStudents(courseCohortId, search, invitationStatus, pageable));
    }

    /** This implementation delegates adding one email to the service layer. */
    @Override
    @RequirePermission(value = ENROLLMENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<StudentRosterEntryDto> addStudentRosterEntry(
            UUID courseCohortId, AddStudentRosterEntryRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(studentRosterEntryService.add(courseCohortId, request.getInstitutionalEmail()));
    }

    /** This implementation delegates the template download to the service layer. */
    @Override
    @RequirePermission(value = ENROLLMENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<String> downloadStudentTemplate(UUID courseCohortId) {
        String template = studentTemplateService.buildStudentTemplate(courseCohortId);
        return ResponseEntity.ok()
                .contentType(TEXT_CSV_UTF8)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        String.format(Locale.ROOT, FILE_NAME_PATTERN, courseCohortId))
                .body(template);
    }

    /** This implementation delegates the roster export to the service layer. */
    @Override
    @RequirePermission(value = ENROLLMENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<String> downloadStudentRoster(UUID courseCohortId) {
        String roster = studentTemplateService.buildStudentRoster(courseCohortId);
        return ResponseEntity.ok()
                .contentType(TEXT_CSV_UTF8)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        String.format(Locale.ROOT, ROSTER_FILE_NAME_PATTERN, courseCohortId))
                .body(roster);
    }

    /** This implementation delegates the roster processing to the service layer. */
    @Override
    @RequirePermission(value = ENROLLMENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<StudentRosterUploadSummaryDto> uploadStudentTemplate(
            UUID courseCohortId, MultipartFile file) {
        String csvContent = structureValidator.readAndValidate(file);
        StudentRosterUploadSummaryDto summary =
                studentRosterProcessingService.process(courseCohortId, csvContent);
        return ResponseEntity.ok(summary);
    }
}
