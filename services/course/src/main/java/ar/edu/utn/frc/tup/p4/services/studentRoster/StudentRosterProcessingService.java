package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.dtos.StudentRosterCsvErrorDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterUploadSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSettingsValidator;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Processes the students of the CSV template adding them to a Course Cohort.
 */
@Service
public class StudentRosterProcessingService {

    /** Name of the institutional email column. */
    public static final String INSTITUTIONAL_EMAIL_FIELD = "institutional_email";

    /** Field name used when the whole row is invalid. */
    public static final String ROW_FIELD = "row";

    /** Message returned when a row does not contain exactly one email column. */
    public static final String COLUMN_COUNT_MESSAGE =
            "The row must contain exactly one institutional_email column";

    /** Message returned when the institutional email is missing. */
    public static final String INSTITUTIONAL_EMAIL_REQUIRED_MESSAGE =
            "institutional_email is required";

    /** Message returned when the institutional email is not valid. */
    public static final String INSTITUTIONAL_EMAIL_INVALID_MESSAGE =
            "institutional_email must be a valid email of at most "
                    + StudentRoster.MAX_INSTITUTIONAL_EMAIL_LENGTH + " characters";

    /** Message returned when the student is already in the Course Cohort. */
    public static final String EXISTING_STUDENT_MESSAGE =
            "The student is already enrolled in the cohort";

    /** Message returned when the student appears more than once in the file. */
    public static final String DUPLICATED_ROW_MESSAGE =
            "The student appears more than once in the file";

    /** Maximum active students allowed for a Course Cohort. */
    public static final int MAX_ACTIVE_STUDENTS = CohortSettingsValidator.MAX_STUDENTS_LIMIT;

    /** Message returned when the upload would exceed the Course Cohort capacity. */
    public static final String MAX_ACTIVE_STUDENTS_MESSAGE =
            "The cohort would exceed the maximum of " + MAX_ACTIVE_STUDENTS + " active students";

    /** Delimiter that encloses a CSV cell between quotes. */
    private static final char QUOTE_DELIMITER = '"';

    /** Delimiter that separates the columns of a CSV line. */
    private static final char COLUMN_DELIMITER = ',';

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Authorization rules for the students of a Course Cohort. */
    private final CourseCohortAccessService accessService;

    /** CSV template structure validation. */
    private final StudentRosterCsvStructureValidator structureValidator;

    /** Provider of the authenticated gateway user identifier. */
    private final CurrentUserProvider currentUserProvider;

    /** Invites the entries loaded into a cohort that is already active. */
    private final InvitationService invitationService;

    /**
     * Creates the processing service.
     * @param rosterPersistence roster persistence access
     * @param cohortAccessService authorization rules for the students
     * @param csvStructureValidator CSV template structure validation
     * @param userProvider provider of the gateway user identifier
     * @param invitations invites the entries loaded into an active cohort
     */
    public StudentRosterProcessingService(StudentRosterRepository rosterPersistence,
                                          CourseCohortAccessService cohortAccessService,
                                          StudentRosterCsvStructureValidator csvStructureValidator,
                                          CurrentUserProvider userProvider,
                                          InvitationService invitations) {
        this.rosterRepository = rosterPersistence;
        this.accessService = cohortAccessService;
        this.structureValidator = csvStructureValidator;
        this.currentUserProvider = userProvider;
        this.invitationService = invitations;
    }

    /**
     * Processes the CSV of the Course Cohort and persists the valid rows.
     * @param courseCohortId identifier of the Course Cohort
     * @param csvContent content of the uploaded CSV
     * @return summary of the processed, added, duplicated and rejected rows
     */
    @Transactional
    public StudentRosterUploadSummaryDto process(
            UUID courseCohortId, String csvContent) {
        accessService.ensureCanEdit(courseCohortId);
        structureValidator.validate(csvContent);

        List<String> lines = splitLines(csvContent);
        UUID userId = currentUserProvider.getUserId();
        RosterDuplicateTracker duplicates = new RosterDuplicateTracker(
                rosterRepository.findInstitutionalEmailsByCourseCohortIdAndActiveTrue(courseCohortId));
        List<StudentRoster> toInsert = new ArrayList<>();
        List<StudentRosterCsvErrorDto> errors = new ArrayList<>();
        int processedCount = 0;
        int duplicateCount = 0;
        int rejectedCount = 0;

        for (int index = 1; index < lines.size(); index++) {
            String line = lines.get(index);
            if (line.isBlank()) {
                continue;
            }
            processedCount++;
            long rowNumber = index + 1;

            RosterRow row = parseRow(splitCsvLine(line), rowNumber, errors);
            if (row == null) {
                rejectedCount++;
                continue;
            }
            Optional<RosterDuplicateTracker.Collision> collision =
                    duplicates.claim(row.institutionalEmail());
            if (collision.isPresent()) {
                errors.add(error(rowNumber, collision.get().field(), collision.get().message()));
                duplicateCount++;
                continue;
            }
            toInsert.add(StudentRoster.builder()
                    .courseCohort(CourseCohort.builder().id(courseCohortId).build())
                    .institutionalEmail(row.institutionalEmail())
                    .createdUser(userId)
                    .active(true)
                    .build());
        }

        int addedCount = toInsert.size();
        // Se cuentan filas y no legajos: con el padron solo mail los legajos son nulos.
        long activeCount = rosterRepository.countByCourseCohortIdAndActiveTrue(courseCohortId);
        if (activeCount + addedCount > MAX_ACTIVE_STUDENTS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, MAX_ACTIVE_STUDENTS_MESSAGE);
        }
        if (addedCount > 0) {
            // Con la cohorte activa se invita enseguida; en borrador espera la activacion.
            invitationService.inviteLoaded(courseCohortId, rosterRepository.saveAll(toInsert));
        }
        return new StudentRosterUploadSummaryDto()
                .processedCount(processedCount)
                .addedCount(addedCount)
                .duplicateCount(duplicateCount)
                .rejectedCount(rejectedCount)
                .errors(errors);
    }

    /**
     * Reads a CSV row and validates it, collecting an error for each problem
     * found instead of failing the whole file.
     * @param cells cells of the row
     * @param rowNumber number of the row being validated
     * @param errors collected row errors
     * @return the parsed row, or null when the row cannot be persisted
     */
    private RosterRow parseRow(List<String> cells, long rowNumber,
                               List<StudentRosterCsvErrorDto> errors) {
        if (!hasAcceptedColumnCount(cells.size())) {
            errors.add(error(rowNumber, ROW_FIELD, COLUMN_COUNT_MESSAGE));
            return null;
        }
        String institutionalEmail = RosterEmails.normalize(cells.get(0));
        if (!hasValidEmail(institutionalEmail, rowNumber, errors)) {
            return null;
        }
        return new RosterRow(institutionalEmail);
    }

    /**
     * Tells whether a row has exactly one email cell.
     * @param columnCount number of cells of the row
     * @return true when the row matches one of the accepted template widths
     */
    private boolean hasAcceptedColumnCount(int columnCount) {
        return columnCount == StudentTemplateService.STUDENT_TEMPLATE_COLUMN_COUNT;
    }

    private boolean hasValidEmail(String institutionalEmail, long rowNumber,
                                  List<StudentRosterCsvErrorDto> errors) {
        if (institutionalEmail.isEmpty()) {
            errors.add(
                    error(rowNumber, INSTITUTIONAL_EMAIL_FIELD, INSTITUTIONAL_EMAIL_REQUIRED_MESSAGE));
            return false;
        }
        if (!RosterEmails.isValid(institutionalEmail)) {
            errors.add(error(rowNumber, INSTITUTIONAL_EMAIL_FIELD, INSTITUTIONAL_EMAIL_INVALID_MESSAGE));
            return false;
        }
        return true;
    }

    private StudentRosterCsvErrorDto error(long rowNumber, String field, String message) {
        return new StudentRosterCsvErrorDto()
                .rowNumber(rowNumber)
                .field(field)
                .message(message);
    }

    private List<String> splitLines(String csvContent) {
        return List.of(csvContent.split("\\r?\\n", -1));
    }

    private List<String> splitCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean insideQuotes = false;
        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (character == QUOTE_DELIMITER) {
                insideQuotes = !insideQuotes;
            } else if (character == COLUMN_DELIMITER && !insideQuotes) {
                cells.add(current.toString());
                current.setLength(0);
            } else {
                current.append(character);
            }
        }
        cells.add(current.toString());
        return cells;
    }

    /**
     * One validated row of the students CSV, ready to be persisted.
     *
     * @param institutionalEmail normalized institutional email
     */
    private record RosterRow(String institutionalEmail) {
    }
}
