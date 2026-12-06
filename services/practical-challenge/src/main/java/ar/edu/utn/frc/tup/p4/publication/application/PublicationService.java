package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.DuplicatePublicationException;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.FreezeOutcome;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationFreezer;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationRequest;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * Idempotent freeze of a challenge, at activation and after every edit of a published challenge. It decides
 * between freezing, replaying and refusing; it reads no Git and calls no other service, so the caller supplies the
 * evidence it observed.
 *
 * <ul>
 *   <li>The same operation with the same request replays the stored freeze, even after newer revisions.</li>
 *   <li>The same operation with another request is {@code OPERATION_REUSED}.</li>
 *   <li>Another operation that asks for the content of the newest revision returns that revision.</li>
 *   <li>Another operation that asks for different content appends the next revision: a published definition is
 *       never rewritten, an edited one becomes revision N+1 and the attempts already started keep theirs.</li>
 *   <li>Two operations racing for the same next revision: one stores it; the other gets it back when the content
 *       is the same, or {@code REVISION_RACE} and stores nothing, so it can be asked again.</li>
 *   <li>A refusal stores nothing, so the same operation can be retried once the cause is fixed.</li>
 * </ul>
 */
@SuppressWarnings("PMD.CommentSize")
public class PublicationService {

    /** Durable publications. */
    private final PublicationStore store;

    /** Source of the storage instant. */
    private final Clock clock;

    /** What happened to the request. */
    public enum Status {
        /** A new publication was stored. */
        FROZEN,
        /** An equivalent publication already existed and is returned unchanged. */
        REPLAYED,
        /** Nothing could be frozen; nothing was stored. */
        REJECTED,
        /** The request contradicts a stored publication. */
        CONFLICT
    }

    /**
     * Answer of a freeze.
     * @param status what happened
     * @param publication the stored publication, null when rejected or in conflict
     * @param diagnostics the reasons for a rejection or a conflict
     */
    public record Result(Status status, StoredPublication publication, List<PublicationDiagnostic> diagnostics) {

        /** Copies the diagnostics. */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
        public Result {
            diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        }
    }

    /**
     * Creates the service.
     * @param publicationStore the durable store
     * @param timeSource the clock
     */
    public PublicationService(PublicationStore publicationStore, Clock timeSource) {
        this.store = publicationStore;
        this.clock = timeSource;
    }

    /**
     * Freezes, replays or refuses.
     * @param request what the activation expects
     * @param evidence what the caller observed from verified sources
     * @return the outcome
     */
    public Result freeze(PublicationRequest request, PublicationEvidence evidence) {
        FreezeOutcome probe = PublicationFreezer.freeze(request, evidence);
        boolean wellFormed = probe.diagnostics().stream().noneMatch(item -> "REQUEST_INVALID".equals(item.code()));
        if (!wellFormed) {
            return new Result(Status.REJECTED, null, probe.diagnostics());
        }
        String fingerprint = PublicationFreezer.fingerprint(request);
        Optional<StoredPublication> byOperation = store.findByOperation(request.challengeId(),
                request.operationId());
        if (byOperation.isPresent()) {
            return sameOperation(byOperation.get(), fingerprint);
        }
        if (!probe.frozen()) {
            return new Result(Status.REJECTED, null, probe.diagnostics());
        }
        Optional<StoredPublication> latest = store.findLatest(request.challengeId());
        if (latest.isPresent() && sameContent(latest.get(), probe)) {
            return new Result(Status.REPLAYED, latest.get(), List.of());
        }
        int next = latest.map(found -> found.revisionNumber() + 1).orElse(PublicationStore.FIRST_REVISION);
        StoredPublication candidate = new StoredPublication(request.operationId(), fingerprint, probe.snapshot(),
                clock.instant(), next);
        try {
            return new Result(Status.FROZEN, store.save(candidate), List.of());
        } catch (DuplicatePublicationException lostRace) {
            return store.findByOperation(request.challengeId(), request.operationId())
                    .map(found -> sameOperation(found, fingerprint))
                    .or(() -> store.findLatest(request.challengeId()).map(found -> afterLostRace(found, probe)))
                    .orElseThrow(() -> lostRace);
        }
    }

    private static boolean sameContent(StoredPublication stored, FreezeOutcome probe) {
        return stored.snapshot().revision().equals(probe.snapshot().revision());
    }

    private static Result sameOperation(StoredPublication stored, String fingerprint) {
        if (stored.fingerprint().equals(fingerprint)) {
            return new Result(Status.REPLAYED, stored, List.of());
        }
        return conflict("OPERATION_REUSED", "The operation id was already used for a different request.");
    }

    private static Result afterLostRace(StoredPublication winner, FreezeOutcome probe) {
        if (sameContent(winner, probe)) {
            return new Result(Status.REPLAYED, winner, List.of());
        }
        return conflict("REVISION_RACE", "Another revision of the challenge was stored at the same time; ask again.");
    }

    private static Result conflict(String code, String message) {
        return new Result(Status.CONFLICT, null, List.of(new PublicationDiagnostic(code, null, message)));
    }
}
