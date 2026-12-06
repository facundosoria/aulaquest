package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.error.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCreationIdempotencyEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeCreationIdempotencyRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes a challenge creation idempotent: the key row and the draft are written in one transaction, so
 * a failure releases the key too, and a concurrent twin waits on the key row until the first one commits.
 */
// PMD CommentSize choca con Checkstyle, que exige @param/@return: se documenta igual y se silencia solo esta regla.
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class ChallengeCreationIdempotencyService {
    /** Claim rows. */
    private final ChallengeCreationIdempotencyRepository idempotency;
    /** Serializes the original response so a replay can return it as it was. */
    private final ObjectMapper mapper;

    /**
     * Creates the draft once per key and replays the original response afterwards.
     * @param organizationId organization of the author
     * @param author author the key belongs to
     * @param key idempotency key sent by the client
     * @param fingerprint digest of the request the key came with
     * @param creation writes the draft; it joins this transaction and runs at most once per key
     * @return the draft just created, or the original response when the key was already used
     * @throws IdempotencyKeyConflictException when the key was used with different content
     */
    @Transactional
    public ChallengeResponse create(UUID organizationId, UUID author, String key, String fingerprint,
            Supplier<ChallengeResponse> creation) {
        int claimed = idempotency.claim(organizationId, author, key, fingerprint);
        ChallengeCreationIdempotencyEntity row = idempotency.findForUpdate(organizationId, author, key)
                .orElseThrow();
        if (!row.getRequestFingerprint().equals(fingerprint)) {
            throw new IdempotencyKeyConflictException();
        }
        if (claimed == 0 && row.getResponseBody() != null) {
            try {
                return mapper.readValue(row.getResponseBody(), ChallengeResponse.class);
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Stored challenge response is invalid", exception);
            }
        }
        if (claimed == 0) {
            throw new IllegalStateException("Idempotency claim has no stored response");
        }
        ChallengeResponse response = creation.get();
        try {
            row.setChallengeId(response.id());
            row.setResponseBody(mapper.writeValueAsString(response));
            idempotency.save(row);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Challenge response cannot be serialized", exception);
        }
        return response;
    }
}
