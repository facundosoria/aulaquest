package ar.edu.utn.frc.tup.p4.services.courseCohort;

import java.util.List;
import java.util.UUID;

/**
 * Raw query parameters of the participants list, as received by the API.
 *
 * @param role optional role filter, with its aliases
 * @param search optional free text search
 * @param statuses optional statuses to keep; null or empty keeps every status
 * @param groupId optional group filter
 * @param withoutGroup true keeps only the participants that belong to no group
 * @param sort optional order of the list; null or blank orders by name
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortParticipantQuery(String role, String search, List<String> statuses, UUID groupId,
                                     boolean withoutGroup, String sort) {
    /**
     * Query without filters.
     *
     * @return empty query
     */
    public static CohortParticipantQuery none() {
        return new CohortParticipantQuery(null, null, null, null, false, null);
    }
}
