package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlertRecipients;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Students who receive a manual alert: the roster of the course, or the
 * chosen students it holds (#11865). The roster is read once per alert.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ManualAlertRecipientResolver {

    /** Roster of the course. */
    private final CohortSummaryQuery cohortSummaryQuery;

    /**
     * Resolves and checks the recipients of an alert.
     *
     * @param recipients whether the whole course or the chosen students
     * @param chosen the chosen students, without nulls or repetitions
     * @param courseId trimmed course identifier
     * @return the distinct students to notify, never empty
     */
    public List<UUID> resolve(final ManualAlertRecipients recipients, final List<UUID> chosen,
                              final String courseId) {
        if (recipients == ManualAlertRecipients.SELECTED) {
            if (chosen.isEmpty()) {
                throw new IllegalArgumentException("student_ids must name at least one student when "
                        + "recipients is SELECTED");
            }
            final Set<UUID> roster = rosterStudents(courseId);
            for (UUID studentId : chosen) {
                if (!roster.contains(studentId)) {
                    throw new IllegalArgumentException("Student " + studentId + " is not enrolled in course "
                            + courseId);
                }
            }
            return chosen;
        }
        if (!chosen.isEmpty()) {
            throw new IllegalArgumentException("student_ids must be empty when recipients is ALL_COURSE");
        }
        final Set<UUID> roster = rosterStudents(courseId);
        if (roster.isEmpty()) {
            throw new IllegalArgumentException("Course " + courseId + " has no enrolled students to notify");
        }
        return List.copyOf(roster);
    }

    /**
     * Students enrolled in the course, in roster order. A row whose id is not
     * a UUID is skipped and only counted in the log, never with the raw id.
     * @param courseId trimmed course identifier
     * @return the distinct enrolled students, never null
     */
    private Set<UUID> rosterStudents(final String courseId) {
        final Set<UUID> students = new LinkedHashSet<>();
        int skipped = 0;
        for (CohortRosterDto row : cohortSummaryQuery.getCohortRoster(courseId)) {
            final Optional<UUID> studentId = parseStudentId(row.getStudentId());
            if (studentId.isPresent()) {
                students.add(studentId.get());
            } else {
                skipped++;
            }
        }
        if (skipped > 0) {
            log.warn("Skipped {} roster rows of course {} whose student id is not a UUID", skipped, courseId);
        }
        return students;
    }

    private static Optional<UUID> parseStudentId(final String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(rawId.trim()));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
