package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationEvidenceSource.Observation;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationService.Result;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationService.Status;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;

/**
 * The boundary a caller (Motor) uses to ask Practical to freeze a draft. It is fail-closed: while the feature is
 * off nothing is read or stored. The expected revision is observed here from the canonical refs and the caller's
 * opaque {@code draft_revision} is pinned next to it, so the freeze is always of what Practical itself verified.
 *
 * <p>The caller names the organization it acts for, and that organization must own the persisted challenge. The
 * check runs before any publication is looked up, so neither a fresh freeze nor a replay of a foreign
 * publication is possible; a foreign or unknown challenge is the same generic 404.
 *
 * <p>A retry of an operation that already froze is answered from the store, before Git is read, so it replays
 * even after the refs moved. The same operation with another {@code draft_revision} is
 * {@code OPERATION_REUSED}.
 */
@SuppressWarnings("PMD.CommentSize")
public class PublicationFreezeService {

    /** Whether the freeze is switched on. */
    private final BooleanSupplier enabled;

    /** Observes the canonical state. */
    private final PublicationEvidenceSource evidence;

    /** Idempotent freeze. */
    private final PublicationService freezer;

    /** Durable publications. */
    private final PublicationStore store;

    /** Whether a challenge is persisted under an organization. */
    private final BiPredicate<String, UUID> ownership;

    /** Judges the content that would be published. */
    private final PublicationContentGate contentGate;

    /** What happened to the call. */
    public enum Outcome {
        /** The feature flag is off; nothing was read or stored. */
        DISABLED,
        /** A new publication was stored. */
        FROZEN,
        /** The stored publication is returned unchanged. */
        REPLAYED,
        /** Nothing could be frozen; nothing was stored. */
        REJECTED,
        /** The call contradicts a stored publication. */
        CONFLICT
    }

    /**
     * Answer of a call.
     * @param outcome what happened
     * @param publication the stored publication, null unless frozen or replayed
     * @param diagnostics the reasons for a refusal
     */
    public record Answer(Outcome outcome, StoredPublication publication, List<PublicationDiagnostic> diagnostics) {

        /** Copies the diagnostics. */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
        public Answer {
            diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        }
    }

    /**
     * Creates the service.
     * @param enabledFlag whether the freeze is switched on
     * @param evidenceSource observes the canonical state
     * @param publicationService the idempotent freeze
     * @param publicationStore the durable publications
     * @param challengeOwnership whether a challenge id is persisted under an organization id
     * @param gate judges the content that would be published
     */
    public PublicationFreezeService(BooleanSupplier enabledFlag, PublicationEvidenceSource evidenceSource,
            PublicationService publicationService, PublicationStore publicationStore,
            BiPredicate<String, UUID> challengeOwnership, PublicationContentGate gate) {
        this.enabled = enabledFlag;
        this.evidence = evidenceSource;
        this.freezer = publicationService;
        this.store = publicationStore;
        this.ownership = challengeOwnership;
        this.contentGate = gate;
    }

    /**
     * Freezes, replays or refuses.
     * @param challengeId the challenge
     * @param operationId idempotency key of the activation attempt
     * @param draftRevision opaque revision of the academic definition, owned by the caller
     * @param requestedBy the professor on whose behalf the refs are read
     * @param organizationId the organization the caller acts for, which must own the challenge
     * @return the answer
     * @throws ResourceNotFoundException when the challenge is unknown or belongs to another organization
     */
    public Answer freeze(String challengeId, String operationId, String draftRevision, String requestedBy,
            UUID organizationId) {
        if (!enabled.getAsBoolean()) {
            return refused(Outcome.DISABLED, "PUBLICATION_FREEZE_DISABLED",
                    "Publication freezing is not enabled in this deployment.");
        }
        if (blank(challengeId) || blank(operationId) || blank(draftRevision) || blank(requestedBy)) {
            return refused(Outcome.REJECTED, "REQUEST_INVALID",
                    "challenge_id, operation_id, draft_revision and requested_by are required.");
        }
        if (organizationId == null || !ownership.test(challengeId, organizationId)) {
            throw new ResourceNotFoundException();
        }
        Optional<StoredPublication> byOperation = store.findByOperation(challengeId, operationId);
        if (byOperation.isPresent()) {
            return sameOperation(byOperation.get(), draftRevision);
        }
        Observation observed = evidence.observe(challengeId, requestedBy);
        if (PublicationEvidenceSource.ABSENT.equals(observed.compositionState())) {
            return refused(Outcome.REJECTED, "COMPOSITION_ABSENT_LEGACY",
                    "There is no composition to freeze; a legacy challenge is never given a manufactured snapshot.");
        }
        if (PublicationEvidenceSource.INVALID.equals(observed.compositionState())) {
            return refused(Outcome.REJECTED, "COMPOSITION_NOT_PUBLISHABLE",
                    "The composition cannot be read as a version 2 topology.");
        }
        PublicationEvidence seen = observed.evidence();
        if (seen.mainSha() == null) {
            return refused(Outcome.REJECTED, "TEMPLATE_NOT_PROVISIONED",
                    "The challenge repository is not ready yet, so there is no saved template to freeze. "
                            + "Wait for provisioning to finish and publish again.");
        }
        if (seen.ledgerVersionId() == null) {
            return refused(Outcome.REJECTED, "TEMPLATE_VERSION_PENDING",
                    "The template has no finalized version yet: a template save or sync is still running or did "
                            + "not complete. Wait for it to finish (or save the template again) and publish again.");
        }
        List<PublicationDiagnostic> contentProblems = contentGate.problems(challengeId, seen, observed.files());
        if (!contentProblems.isEmpty()) {
            return new Answer(Outcome.REJECTED, null, contentProblems);
        }
        PublicationRequest request = new PublicationRequest(challengeId, operationId, draftRevision, seen.mainSha(),
                seen.testsSha(), seen.ledgerVersionId(), seen.compositionSha256(), seen.compositionCanonicalSha256(),
                seen.evaluationSha256());
        return answerOf(freezer.freeze(request, seen));
    }

    private static Answer sameOperation(StoredPublication stored, String draftRevision) {
        if (stored.snapshot().draftRevision().equals(draftRevision)) {
            return new Answer(Outcome.REPLAYED, stored, List.of());
        }
        return refused(Outcome.CONFLICT, "OPERATION_REUSED",
                "The operation id was already used for a different request.");
    }

    private static Answer answerOf(Result result) {
        Outcome outcome = switch (result.status()) {
            case FROZEN -> Outcome.FROZEN;
            case REPLAYED -> Outcome.REPLAYED;
            case REJECTED -> Outcome.REJECTED;
            case CONFLICT -> Outcome.CONFLICT;
        };
        boolean stored = result.status() == Status.FROZEN || result.status() == Status.REPLAYED;
        return new Answer(outcome, stored ? result.publication() : null, result.diagnostics());
    }

    private static Answer refused(Outcome outcome, String code, String message) {
        return new Answer(outcome, null, List.of(new PublicationDiagnostic(code, null, message)));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
