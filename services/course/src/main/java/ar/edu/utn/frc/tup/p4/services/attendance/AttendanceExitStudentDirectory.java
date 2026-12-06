package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.entities.CohortParticipantView;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * What the scanning phone shows to identify a student: name, student number and profile
 * photo. It also works for a phone without a session, so it never relies on the
 * organization of the request: the organization comes from the cohort of the class.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class AttendanceExitStudentDirectory {

    /** Logs a profile that could not be read; the card is shown without photo. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttendanceExitStudentDirectory.class);

    /** Students of the cohort with the names of the roster. */
    private final CohortParticipantRepository participantRepository;

    /** Student numbers of the cohort. */
    private final EnrollmentRepository enrollmentRepository;

    /** Cohorts, to know their organization. */
    private final CourseCohortRepository cohortRepository;

    /** Profiles of users-service, for the photo. */
    private final UsersProfileClient usersProfileClient;

    /**
     * Identity of a student.
     *
     * @param studentId student user identifier
     * @param fullName name to show, null when unknown
     * @param studentNumber student number, null when unknown
     * @param avatarUrl temporary address of the profile photo, null when there is none
     */
    public record StudentCard(UUID studentId, String fullName, String studentNumber, String avatarUrl) {
    }

    /**
     * Finds the identity of a student of a cohort.
     *
     * @param courseCohortId cohort of the class
     * @param studentId student user identifier
     * @return the card, with null fields for what is unknown
     */
    @Transactional(readOnly = true)
    public StudentCard find(UUID courseCohortId, UUID studentId) {
        CohortParticipantView row = participantRepository.findAttendanceRoster(courseCohortId).stream()
                .filter(candidate -> studentId.equals(candidate.getUserId()))
                .findFirst().orElse(null);
        String number = enrollmentRepository.findActiveWithStudentNumber(courseCohortId).stream()
                .filter(enrollment -> studentId.equals(enrollment.getStudentId()))
                .map(Enrollment::getStudentNumber)
                .findFirst().orElse(null);
        Map<?, ?> profile = profileOf(courseCohortId, studentId);
        String name = rosterName(row);
        if (name == null) {
            name = profileName(profile);
        }
        return new StudentCard(studentId, name, number, text(profile, "avatar_url", "avatarUrl"));
    }

    private Map<?, ?> profileOf(UUID courseCohortId, UUID studentId) {
        UUID organizationId = cohortRepository.findById(courseCohortId)
                .map(CourseCohort::getOrganizationId).orElse(null);
        if (organizationId == null) {
            return Map.of();
        }
        try {
            Object profile = usersProfileClient.fetchProfile(studentId.toString(), organizationId);
            return profile instanceof Map<?, ?> map ? map : Map.of();
        } catch (RuntimeException ex) {
            // The photo only helps the professor: without it the card shows the name and number.
            LOGGER.debug("Profile of student {} could not be read: {}", studentId, ex.getMessage());
            return Map.of();
        }
    }

    private static String rosterName(CohortParticipantView row) {
        if (row == null) {
            return null;
        }
        String joined = (blankToEmpty(row.getFirstName()) + " " + blankToEmpty(row.getLastName())).trim();
        if (!joined.isEmpty()) {
            return joined;
        }
        return row.getEmail();
    }

    private static String profileName(Map<?, ?> profile) {
        String first = text(profile, "first_names", "firstNames", "first_name", "firstName");
        String last = text(profile, "last_names", "lastNames", "last_name", "lastName");
        String joined = (blankToEmpty(first) + " " + blankToEmpty(last)).trim();
        return joined.isEmpty() ? null : joined;
    }

    private static String text(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value instanceof String string && !string.isBlank()) {
                return string;
            }
        }
        return null;
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
