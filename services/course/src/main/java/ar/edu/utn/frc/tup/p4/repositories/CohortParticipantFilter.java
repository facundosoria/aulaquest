package ar.edu.utn.frc.tup.p4.repositories;

import java.util.List;
import java.util.UUID;

// Normalized filters of the cohort participants query; null or empty means no filter.
@SuppressWarnings("PMD.CommentSize")
public record CohortParticipantFilter(
        // course cohort identifier
        UUID cohortId,
        // exact view role
        String role,
        // view statuses to keep; any of them matches
        List<String> statuses,
        // group the student must actively belong to
        UUID groupId,
        // true keeps only the participants that belong to no group
        boolean withoutGroup,
        // lower case words without accents; all must match
        List<String> searchTokens,
        // lowercase emails of the accounts whose name matched the search; they match too
        List<String> nameEmails,
        // ids of the accounts whose name matched the search; they match too
        List<UUID> nameUserIds) {
}
