package ar.edu.utn.frc.tup.p4.services.studentRoster;

import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Decides whether a row of a CSV upload repeats an email the cohort holds, or
 * one an earlier row of the same file claimed.
 */
final class RosterDuplicateTracker {

    /** Normalized emails the cohort already holds. */
    private final Set<String> existingEmails = new HashSet<>();

    /** Normalized emails claimed by earlier rows of this upload. */
    private final Set<String> claimedEmails = new HashSet<>();

    /**
     * Starts the tracker with what the cohort already holds.
     * @param emails emails of the roster, in any case
     */
    RosterDuplicateTracker(Collection<String> emails) {
        emails.forEach(email -> existingEmails.add(RosterEmails.normalize(email)));
    }

    /**
     * Claims the row for this upload, unless it repeats something taken.
     * @param email normalized email of the row
     * @return what collided, or empty when the row was claimed
     */
    Optional<Collision> claim(String email) {
        Optional<Collision> collision = findCollision(email);
        if (collision.isEmpty()) {
            claimedEmails.add(email);
        }
        return collision;
    }

    private Optional<Collision> findCollision(String email) {
        if (existingEmails.contains(email)) {
            return Optional.of(existing(StudentRosterProcessingService.INSTITUTIONAL_EMAIL_FIELD));
        }
        if (claimedEmails.contains(email)) {
            return Optional.of(repeated(StudentRosterProcessingService.INSTITUTIONAL_EMAIL_FIELD));
        }
        return Optional.empty();
    }

    private Collision existing(String field) {
        return new Collision(field, StudentRosterProcessingService.EXISTING_STUDENT_MESSAGE);
    }

    private Collision repeated(String field) {
        return new Collision(field, StudentRosterProcessingService.DUPLICATED_ROW_MESSAGE);
    }

    /**
     * The column that collided and the reason returned for the row.
     * @param field CSV column that holds the repeated value
     * @param message explanation returned for the row
     */
    record Collision(String field, String message) {
    }
}
