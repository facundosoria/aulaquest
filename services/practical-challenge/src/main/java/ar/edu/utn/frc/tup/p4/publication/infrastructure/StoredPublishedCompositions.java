package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.domain.FrozenComponent;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationFreezer;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reads the frozen composition an attempt is pinned to from the publication store. The stored text is trusted
 * only when it still hashes to the frozen {@code composition_sha256} and the publication still names the
 * identity and revision the attempt recorded; anything else fails closed instead of falling back to Git.
 */
@Component
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class StoredPublishedCompositions implements PublishedCompositionPort {

    /** Setting reported when the frozen plan cannot be trusted. */
    private static final String SETTING = "publication.composition";

    /** Frozen tests commit of a publication whose challenge had no tests branch. */
    private static final String ABSENT_SHA = "0".repeat(40);

    /** The bindings that record the publication of each attempt. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /** The frozen publications. */
    private final PublicationStore publications;

    /**
     * Creates the reader.
     * @param bindingRepository the attempt bindings
     * @param store the frozen publications
     */
    public StoredPublishedCompositions(AttemptTemplateBindingJpaRepository bindingRepository,
            PublicationStore store) {
        this.bindings = bindingRepository;
        this.publications = store;
    }

    @Override
    public Optional<PublishedComposition> publishedCompositionOf(AttemptEntity attempt) {
        if (attempt == null || attempt.getId() == null) {
            return Optional.empty();
        }
        Optional<AttemptTemplateBindingEntity> binding = bindings.findById(attempt.getId());
        if (binding.isEmpty() || binding.get().getPublicationId() == null) {
            return Optional.empty();
        }
        String challengeId = attempt.getPracticalChallenge() == null ? null : attempt.getPracticalChallenge().getId();
        PublicationSnapshot snapshot = (challengeId == null ? Optional.<PublicationStore.StoredPublication>empty()
                : publications.findByPublicationId(challengeId, binding.get().getPublicationId()))
                .map(PublicationStore.StoredPublication::snapshot)
                .orElseThrow(() -> unusable("is missing for a pinned attempt"));
        if (!snapshot.publicationId().equals(binding.get().getPublicationId())
                || !snapshot.revision().equals(binding.get().getPublicationRevision())) {
            throw unusable("names another identity than the one the attempt was pinned to");
        }
        return Optional.of(verified(snapshot));
    }

    @Override
    public Optional<PublishedComposition> compositionToPairOf(AttemptEntity attempt) {
        Optional<PublishedComposition> pinned = publishedCompositionOf(attempt);
        if (pinned.isPresent() || attempt == null || attempt.getId() == null
                || attempt.getProvisioningStatus() != ProvisioningStatus.PROVISIONING
                || attempt.getPracticalChallenge() == null || attempt.getPracticalChallenge().getId() == null
                || bindings.findById(attempt.getId()).isPresent()) {
            return pinned;
        }
        // The attempt is still being provisioned, so its binding does not exist yet. The binding will pin the
        // revision the Motor named, or the newest one for an attempt opened before revisions (see
        // AttemptTemplateBindingService), so pair against that one.
        String challengeId = attempt.getPracticalChallenge().getId();
        UUID requested = attempt.getRequestedPublicationId();
        return (requested == null ? publications.findLatest(challengeId)
                : publications.findByPublicationId(challengeId, requested))
                .map(PublicationStore.StoredPublication::snapshot)
                .map(StoredPublishedCompositions::verified);
    }

    private static PublishedComposition verified(PublicationSnapshot snapshot) {
        if (!PublicationFreezer.matchesRawHash(snapshot.compositionJson(), snapshot.compositionSha256())) {
            throw unusable("has no frozen composition text that hashes to composition_sha256");
        }
        CompositionDocument document;
        try {
            document = CompositionParser.parsePublic(snapshot.compositionJson().getBytes(StandardCharsets.UTF_8))
                    .document();
        } catch (InvalidCompositionException unreadable) {
            throw unusable("holds a frozen composition that no longer parses");
        }
        Map<String, String> digests = snapshot.components().stream()
                .collect(Collectors.toMap(FrozenComponent::id, FrozenComponent::runtimeDigest,
                        (first, second) -> first));
        String testsSha = snapshot.testsSha() == null || ABSENT_SHA.equals(snapshot.testsSha()) ? null
                : snapshot.testsSha();
        return new PublishedComposition(snapshot.publicationId(), snapshot.revision(), document, digests,
                testsSha, snapshot.declaredComponents());
    }

    private static AssessmentMisconfiguredException unusable(String problem) {
        return new AssessmentMisconfiguredException(SETTING, problem);
    }
}
