package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.mappers.WireKeys;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Set;

/**
 * Enrollment rules of a Course Cohort stored in its settings: the period in
 * which students may enroll and the maximum number of enrolled students.
 * Each rule is optional; a null value means it does not apply.
 * @param enrollmentStartDate first day students may enroll
 * @param enrollmentDeadline last day students may enroll
 * @param maxStudents maximum enrolled students
 */
public record CohortEnrollmentRules(LocalDate enrollmentStartDate,
                                    LocalDate enrollmentDeadline,
                                    Integer maxStudents) {

    /** Settings key holding the first day of the enrollment period. */
    public static final String ENROLLMENT_START_DATE_KEY = "enrollmentStartDate";

    /** Settings key holding the last day of the enrollment period. */
    public static final String ENROLLMENT_DEADLINE_KEY = "enrollmentDeadline";

    /** Settings key holding the maximum number of enrolled students. */
    public static final String MAX_STUDENTS_KEY = "maxStudents";

    /** Enrollment statuses that hold a place in the cohort. */
    public static final Set<EnrollmentStatus> PLACE_HOLDING_STATUSES =
            Set.of(EnrollmentStatus.PENDING, EnrollmentStatus.VALIDATED);

    /**
     * Reads the enrollment rules from a cohort settings map, ignoring missing
     * or malformed values.
     * @param settings cohort settings, may be null
     * @return the rules found in the settings
     */
    public static CohortEnrollmentRules from(Map<String, Object> settings) {
        if (settings == null) {
            return new CohortEnrollmentRules(null, null, null);
        }
        Map<String, Object> document = WireKeys.toDocument(settings);
        return new CohortEnrollmentRules(
                readDate(document.get(ENROLLMENT_START_DATE_KEY)),
                readDate(document.get(ENROLLMENT_DEADLINE_KEY)),
                readPositiveInteger(document.get(MAX_STUDENTS_KEY)));
    }

    /**
     * Tells whether the given day falls inside the enrollment period.
     * @param day day to check
     * @return true when no period bound excludes the day
     */
    public boolean isOpenOn(LocalDate day) {
        boolean started = enrollmentStartDate == null || !day.isBefore(enrollmentStartDate);
        boolean notEnded = enrollmentDeadline == null || !day.isAfter(enrollmentDeadline);
        return started && notEnded;
    }

    /**
     * Tells whether the cohort has no free place for another student.
     * @param enrolledStudents students currently holding a place
     * @return true when a maximum is set and it has been reached
     */
    public boolean isFull(long enrolledStudents) {
        return maxStudents != null && enrolledStudents >= maxStudents;
    }

    private static LocalDate readDate(Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Integer readPositiveInteger(Object value) {
        if (value instanceof Number number && number.intValue() > 0) {
            return number.intValue();
        }
        return null;
    }
}
