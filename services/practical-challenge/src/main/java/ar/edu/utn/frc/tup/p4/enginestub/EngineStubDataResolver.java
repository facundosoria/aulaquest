package ar.edu.utn.frc.tup.p4.enginestub;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Single point to resolve Engine data (title/difficulty) against
 * {@link StubEngineChallengeJpaRepository}: single lookups fail when
 * the row is missing, listings degrade with a fallback. Temporary
 * until the real Engine is integrated.
 */
@Component
@RequiredArgsConstructor
public class EngineStubDataResolver {

    /**
     * Fallback title used in listings when the Engine row for a challenge
     * is missing.
     */
    public static final String FALLBACK_TITLE = "(no engine data)";

    /**
     * Fallback difficulty used in listings when the Engine row for a
     * challenge is missing.
     */
    public static final Difficulty FALLBACK_DIFFICULTY = null;

    /**
     * Logger for this resolver.
     */
    private static final Logger LOG = LoggerFactory.getLogger(EngineStubDataResolver.class);

    /**
     * Stub repository of Engine.
     */
    private final StubEngineChallengeJpaRepository repository;

    /**
     * Resolves a single {@code challengeId}. Propagates
     * {@link IllegalStateException} if there is no Engine data for that
     * id - suitable only for creation/individual lookup flows, where
     * reporting the specific error is correct.
     * @param challengeId the id of the challenge to resolve
     * @return the Engine data for that challenge
     */
    public StubEngineChallengeEntity resolveOrThrow(String challengeId) {
        return repository.findById(challengeId)
                .orElseThrow(() -> new IllegalStateException(
                        "No Engine data found for challengeId " + challengeId));
    }

    /**
     * Resolves in batch the Engine data for a set of {@code challengeId},
     * in a single query ({@code findAllById}), to avoid N+1 when building
     * listings.
     * @param challengeIds the challenge ids to resolve
     * @return the Engine data found, indexed by challengeId
     */
    public Map<String, StubEngineChallengeEntity> resolveBatch(Collection<String> challengeIds) {
        return repository.findAllById(challengeIds).stream()
                .collect(Collectors.toMap(StubEngineChallengeEntity::getId, Function.identity()));
    }

    /**
     * Looks up {@code challengeId} in a batch, falling back to a WARN and
     * a default value when missing.
     * @param batch the batch resolved with {@link #resolveBatch(Collection)}
     * @param challengeId the id of the challenge to look up in the batch
     * @return the Engine data found, or a fallback if missing
     */
    public StubEngineChallengeEntity resolveFromBatchOrFallback(
            Map<String, StubEngineChallengeEntity> batch, String challengeId) {
        StubEngineChallengeEntity data = batch.get(challengeId);
        if (data != null) {
            return data;
        }
        LOG.warn("No Engine data found for challengeId {}; a fallback value is used "
                + "in the listing instead of discarding the row", challengeId);
        return StubEngineChallengeEntity.builder()
                .id(challengeId)
                .title(FALLBACK_TITLE)
                .difficulty(FALLBACK_DIFFICULTY)
                .build();
    }
}
