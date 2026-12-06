package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.util.UUID;

/**
 * Immutable parameters for querying student attempt history.
 *
 * @param page requested zero-based page number
 * @param pageSize requested page size limit
 * @param search optional title search query
 * @param state optional challenge state filter
 * @param type optional challenge type filter
 * @param challengeId optional challenge identifier for deep link focus
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptHistoryQuery(
        int page,
        int pageSize,
        String search,
        AttemptHistoryFilterState state,
        ChallengeType type,
        UUID challengeId) {

    /**
     * Factory that parses wire string state.
     *
     * @param page zero-based page number
     * @param pageSize page size
     * @param search optional title search
     * @param state optional wire state
     * @param type optional challenge type
     * @param challengeId optional focus challenge id
     * @return query record
     */
    public static AttemptHistoryQuery of(
            int page,
            int pageSize,
            String search,
            String state,
            ChallengeType type,
            UUID challengeId) {
        return new AttemptHistoryQuery(
                page, pageSize, search, AttemptHistoryFilterState.fromWire(state), type, challengeId);
    }
}
