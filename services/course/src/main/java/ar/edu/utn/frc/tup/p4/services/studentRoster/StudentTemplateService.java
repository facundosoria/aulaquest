package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.mappers.StudentRosterMapper;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortNameSearch;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSearchTerms;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortAccessService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Business logic that builds the students template and roster of a Course Cohort.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class StudentTemplateService {

    /** Header of the students CSV files. */
    public static final String STUDENT_TEMPLATE_HEADER = "institutional_email";

    /** Number of columns in the students CSV. */
    public static final int STUDENT_TEMPLATE_COLUMN_COUNT = 1;

    /** Wildcard that turns the search term into a LIKE pattern. */
    private static final String WILDCARD = "%";

    /** Error message returned when the user lacks permissions. */
    public static final String FORBIDDEN_MESSAGE =
            CourseCohortAccessService.FORBIDDEN_MESSAGE;

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Authorization rules for the students of a Course Cohort. */
    private final CourseCohortAccessService accessService;

    /** Maps roster pages into the listing response. */
    private final StudentRosterMapper rosterMapper;

    /** Names of the listed people, which the roster does not store. */
    private final StudentRosterNames rosterNames;

    /** Searches the people of the cohort by name, which lives in users-service. */
    private final CohortNameSearch nameSearch;

    /**
     * Creates the service.
     * @param rosterPersistence roster persistence access
     * @param cohortAccessService authorization rules for the cohort students
     * @param mapper roster listing mapper
     * @param names names of the listed people
     * @param cohortNameSearch searches the people of the cohort by name
     */
    public StudentTemplateService(StudentRosterRepository rosterPersistence,
                                  CourseCohortAccessService cohortAccessService,
                                  StudentRosterMapper mapper,
                                  StudentRosterNames names,
                                  CohortNameSearch cohortNameSearch) {
        this.rosterRepository = rosterPersistence;
        this.accessService = cohortAccessService;
        this.rosterMapper = mapper;
        this.rosterNames = names;
        this.nameSearch = cohortNameSearch;
    }

    /**
     * Builds the blank students template: header row only, no data rows, so the
     * roster cannot be read through it. {@link #buildStudentRoster(UUID)} is
     * the download that carries the students.
     * @param courseCohortId identifier of the Course Cohort
     * @return the CSV with its header row and no data rows
     */
    public String buildStudentTemplate(UUID courseCohortId) {
        accessService.ensureCanRead(courseCohortId);
        return STUDENT_TEMPLATE_HEADER;
    }

    /**
     * Builds the students roster CSV of a Course Cohort, with the registered
     * students' institutional emails.
     * @param courseCohortId identifier of the Course Cohort
     * @return the CSV with the header and the registered students
     */
    public String buildStudentRoster(UUID courseCohortId) {
        accessService.ensureCanRead(courseCohortId);
        return buildStudentsCsv(rosterRepository
                .findByCourseCohortIdAndActiveTrueOrderByStudentNumberAsc(courseCohortId));
    }

    /**
     * Lists the students of the official roster of a Course Cohort, one page at
     * a time, narrowed down by student number or institutional email.
     * @param courseCohortId identifier of the Course Cohort
     * @param search student number or institutional email to match; blank for all
     * @param pageable requested page
     * @return page of students ordered by student number
     */
    Page<StudentRoster> findStudents(UUID courseCohortId, String search, Pageable pageable) {
        return findStudents(courseCohortId, search, null, pageable);
    }

    /**
     * Lists the students of the roster, optionally by invitation status, each
     * with the name of its account when it has one.
     * @param courseCohortId identifier of the Course Cohort
     * @param search student number, institutional email or name to match; blank for all
     * @param status invitation status to keep, null for every status
     * @param pageable requested page
     * @return the listing page response
     */
    public StudentRosterPageResponseDto listStudents(UUID courseCohortId, String search,
                                                     InvitationStatusDto status, Pageable pageable) {
        InvitationStatus filter = status == null ? null : InvitationStatus.valueOf(status.name());
        StudentRosterPageResponseDto response =
                rosterMapper.mapToPageResponse(findStudents(courseCohortId, search, filter, pageable));
        rosterNames.fillMissing(courseCohortId, response.getContent());
        return response;
    }

    /**
     * Domain part of {@link #listStudents}.
     * @param courseCohortId identifier of the Course Cohort
     * @param search student number, institutional email or name to match; blank for all
     * @param status invitation status to keep, null for every status
     * @param pageable requested page
     * @return page of students
     */
    Page<StudentRoster> findStudents(UUID courseCohortId, String search,
                                     InvitationStatus status, Pageable pageable) {
        accessService.ensureCanRead(courseCohortId);
        String pattern = toSearchPattern(search);
        if (pattern == null) {
            return status == null
                    ? rosterRepository.findRosterPage(courseCohortId, pageable)
                    : rosterRepository.findRosterPageByStatus(courseCohortId, status, pageable);
        }
        // The roster has no names: the accounts whose name matches are searched by their email.
        List<String> namedEmails = nameSearch.emailsMatching(courseCohortId, CohortSearchTerms.searchable(search));
        if (namedEmails.isEmpty()) {
            return status == null
                    ? rosterRepository.findRosterPageMatching(courseCohortId, pattern, pageable)
                    : rosterRepository.findRosterPageMatchingByStatus(courseCohortId, pattern, status, pageable);
        }
        return status == null
                ? rosterRepository.findRosterPageMatchingOrEmailIn(courseCohortId, pattern, namedEmails, pageable)
                : rosterRepository.findRosterPageMatchingOrEmailInByStatus(
                        courseCohortId, pattern, namedEmails, status, pageable);
    }

    /**
     * Normalizes the search term into a LIKE pattern, or null when the caller
     * did not filter at all or typed fewer letters than a search needs.
     * @param search term provided by the caller
     * @return lowercase pattern wrapped in wildcards, or null when there is no
     *         term to filter by
     */
    private String toSearchPattern(String search) {
        String term = CohortSearchTerms.searchable(search);
        return term == null ? null : WILDCARD + term.toLowerCase(Locale.ROOT) + WILDCARD;
    }

    private String buildStudentsCsv(List<StudentRoster> students) {
        StringBuilder csv = new StringBuilder(STUDENT_TEMPLATE_HEADER);
        for (StudentRoster student : students) {
            csv.append('\n')
                    .append(student.getInstitutionalEmail());
        }
        return csv.toString();
    }
}
