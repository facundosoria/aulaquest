package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterEntryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.mappers.StudentRosterMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Adds one email to the roster of a Course Cohort, with the same permissions,
 * limits and normalization as the CSV upload. When the cohort is already ACTIVE
 * the invitation is sent at once; in a draft it waits for the activation.
 */
@Service
public class StudentRosterEntryService {

    /** Message returned when the email is not an address or does not fit its column. */
    public static final String INVALID_EMAIL_MESSAGE = StudentRosterProcessingService.INSTITUTIONAL_EMAIL_INVALID_MESSAGE;

    /** Message returned when the email is already in the roster. */
    public static final String EXISTING_EMAIL_MESSAGE = StudentRosterProcessingService.EXISTING_STUDENT_MESSAGE;

    /** Unique index that rejects a duplicate email of the same cohort. */
    public static final String DUPLICATE_EMAIL_INDEX = "uq_student_roster_active_email";

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Course Cohort persistence access. */
    private final CourseCohortRepository cohortRepository;

    /** Authorization rules for the students of a Course Cohort. */
    private final CourseCohortAccessService accessService;

    /** Provider of the authenticated gateway user identifier. */
    private final CurrentUserProvider currentUserProvider;

    /** Invites the entry when the cohort is already active. */
    private final InvitationService invitationService;

    /** Maps the stored entry into its response. */
    private final StudentRosterMapper rosterMapper;

    /**
     * @param rosters roster persistence access
     * @param cohorts Course Cohort persistence access
     * @param cohortAccessService authorization rules for the students
     * @param userProvider provider of the gateway user identifier
     * @param invitations invites the entry when the cohort is already active
     * @param mapper roster entry mapper
     */
    public StudentRosterEntryService(StudentRosterRepository rosters, CourseCohortRepository cohorts,
                                     CourseCohortAccessService cohortAccessService,
                                     CurrentUserProvider userProvider, InvitationService invitations,
                                     StudentRosterMapper mapper) {
        this.rosterRepository = rosters;
        this.cohortRepository = cohorts;
        this.accessService = cohortAccessService;
        this.currentUserProvider = userProvider;
        this.invitationService = invitations;
        this.rosterMapper = mapper;
    }

    /**
     * Adds an email to the roster. A duplicate answers 400, like a duplicate CSV row.
     *
     * @param courseCohortId Course Cohort identifier
     * @param institutionalEmail email of the student, in any case
     * @return the stored entry, marked pending when the cohort is active
     */
    @Transactional
    public StudentRosterEntryDto add(UUID courseCohortId, String institutionalEmail) {
        return rosterMapper.mapToDto(addEntry(courseCohortId, institutionalEmail));
    }

    /**
     * Domain part of {@link #add}; runs inside its transaction.
     *
     * @param courseCohortId Course Cohort identifier
     * @param institutionalEmail email of the student, in any case
     * @return the stored entry
     */
    StudentRoster addEntry(UUID courseCohortId, String institutionalEmail) {
        accessService.ensureCanEdit(courseCohortId);
        String email = RosterEmails.normalize(institutionalEmail);
        if (!RosterEmails.isValid(email)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_EMAIL_MESSAGE);
        }
        if (rosterRepository.existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(courseCohortId, email)) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_STUDENT_ALREADY_ENROLLED,
                    EXISTING_EMAIL_MESSAGE);
        }
        if (rosterRepository.countByCourseCohortIdAndActiveTrue(courseCohortId)
                >= StudentRosterProcessingService.MAX_ACTIVE_STUDENTS) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, StudentRosterProcessingService.MAX_ACTIVE_STUDENTS_MESSAGE);
        }
        CourseCohort cohort = cohortRepository.getReferenceById(courseCohortId);
        StudentRoster entry = StudentRoster.builder()
                .courseCohort(cohort)
                .institutionalEmail(email)
                .createdUser(currentUserProvider.getUserId())
                .active(true)
                .build();
        StudentRoster saved;
        try {
            saved = rosterRepository.saveAndFlush(entry);
        } catch (DataIntegrityViolationException lostRace) {
            if (!isDuplicateEmailViolation(lostRace)) {
                throw lostRace;
            }
            throw new RosterDuplicateException(EXISTING_EMAIL_MESSAGE, lostRace);
        }
        invitationService.inviteLoaded(courseCohortId, List.of(saved));
        return saved;
    }

    private boolean isDuplicateEmailViolation(DataIntegrityViolationException violation) {
        String message = String.valueOf(violation.getMostSpecificCause().getMessage());
        return message.contains(DUPLICATE_EMAIL_INDEX);
    }
}
