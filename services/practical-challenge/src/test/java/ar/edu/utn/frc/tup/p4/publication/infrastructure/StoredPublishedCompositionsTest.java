package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.FrozenComponent;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The frozen composition is read from the publication store and trusted only while it is exactly what was frozen. */
class StoredPublishedCompositionsTest {

    private static final String CHALLENGE = "challenge-1";

    private static final String DIGEST = "sha256:" + "d".repeat(64);

    private final AttemptTemplateBindingJpaRepository bindings = mock(AttemptTemplateBindingJpaRepository.class);

    private static String fixture() {
        try (InputStream stream = StoredPublishedCompositionsTest.class
                .getResourceAsStream("/composition/java-csharp-angular.json")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static String sha256(String text) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static PublicationSnapshot snapshot(String text, String rawHash) {
        List<FrozenComponent> components = List.of(
                new FrozenComponent("ledger", "csharp", "dotnet", DIGEST, "BACKEND", "components/ledger", null, null),
                new FrozenComponent("orders", "java", "java", DIGEST, "BACKEND", "components/orders", null, null),
                new FrozenComponent("web", "angular", "node", DIGEST, "FRONTEND", "components/web", null, null));
        return new PublicationSnapshot(CHALLENGE, "draft-1", "a".repeat(40), "b".repeat(40), UUID.randomUUID(),
                rawHash, "2".repeat(64), "3".repeat(64), components, "9".repeat(64), text);
    }

    private static PublicationStore storeWith(PublicationSnapshot snapshot) {
        StoredPublication stored = new StoredPublication("op-1", "4".repeat(64), snapshot, Instant.EPOCH);
        return new PublicationStore() {
            @Override
            public Optional<StoredPublication> findByOperation(String challengeId, String operationId) {
                return Optional.of(stored).filter(item -> challengeId.equals(CHALLENGE));
            }

            @Override
            public Optional<StoredPublication> findLatest(String challengeId) {
                return Optional.of(stored).filter(item -> challengeId.equals(CHALLENGE));
            }

            @Override
            public List<StoredPublication> findAll(String challengeId) {
                return findLatest(challengeId).stream().toList();
            }

            @Override
            public StoredPublication save(StoredPublication publication) {
                throw new UnsupportedOperationException("read only");
            }
        };
    }

    private static AttemptEntity attempt() {
        return AttemptEntity.builder().id("attempt-1")
                .practicalChallenge(PracticalChallengeEntity.builder().id(CHALLENGE).build()).build();
    }

    private void pin(UUID publicationId, String revision) {
        when(bindings.findById("attempt-1")).thenReturn(Optional.of(AttemptTemplateBindingEntity.builder()
                .attemptId("attempt-1").publicationId(publicationId).publicationRevision(revision).build()));
    }

    @Test
    void anAttemptPinnedToNoPublicationHasNoFrozenComposition() throws NoSuchAlgorithmException {
        String text = fixture();
        when(bindings.findById("attempt-1")).thenReturn(Optional.empty());
        StoredPublishedCompositions reader = new StoredPublishedCompositions(bindings,
                storeWith(snapshot(text, sha256(text))));

        assertThat(reader.publishedCompositionOf(attempt())).isEmpty();
        pin(null, null);
        assertThat(reader.publishedCompositionOf(attempt())).isEmpty();
    }

    @Test
    void aPinnedAttemptReadsTheFrozenCompositionAndItsFrozenDigests() throws NoSuchAlgorithmException {
        String text = fixture();
        PublicationSnapshot snapshot = snapshot(text, sha256(text));
        pin(snapshot.publicationId(), snapshot.revision());

        PublishedComposition published = new StoredPublishedCompositions(bindings, storeWith(snapshot))
                .publishedCompositionOf(attempt()).orElseThrow();

        assertThat(published.publicationId()).isEqualTo(snapshot.publicationId());
        assertThat(published.publicationRevision()).isEqualTo(snapshot.revision());
        assertThat(published.testsSha()).isEqualTo("b".repeat(40));
        assertThat(published.document().components()).extracting(component -> component.id())
                .containsExactly("orders", "ledger", "web");
        assertThat(published.runtimeDigests()).containsOnlyKeys("orders", "ledger", "web").containsValue(DIGEST);
    }

    @Test
    void theFrozenDeclaredComponentsReachTheFrozenCompositionAndAnOlderPublicationHasNone()
            throws NoSuchAlgorithmException {
        String text = fixture();
        PublicationSnapshot older = snapshot(text, sha256(text));
        PublicationSnapshot declared = new PublicationSnapshot(older.challengeId(), older.draftRevision(),
                older.mainSha(), older.testsSha(), older.ledgerVersionId(), older.compositionSha256(),
                older.compositionCanonicalSha256(), older.evaluationSha256(), older.components(), older.revision(),
                text, List.of("orders", "ledger"));
        pin(declared.publicationId(), declared.revision());

        assertThat(new StoredPublishedCompositions(bindings, storeWith(declared)).publishedCompositionOf(attempt())
                .orElseThrow().declaredComponents()).containsExactly("orders", "ledger");
        pin(older.publicationId(), older.revision());
        assertThat(new StoredPublishedCompositions(bindings, storeWith(older)).publishedCompositionOf(attempt())
                .orElseThrow().declaredComponents()).isNull();
    }

    @Test
    void aPinnedAttemptNeverFallsBackWhenItsRevisionIsGoneOrLostItsVerifiedText() throws NoSuchAlgorithmException {
        String text = fixture();
        PublicationSnapshot frozen = snapshot(text, sha256(text));

        pin(UUID.randomUUID(), frozen.revision());
        assertThatThrownBy(() -> new StoredPublishedCompositions(bindings, storeWith(frozen))
                .publishedCompositionOf(attempt())).isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining("missing for a pinned attempt");

        PublicationSnapshot tampered = snapshot(text + " ", sha256(text));
        pin(tampered.publicationId(), tampered.revision());
        assertThatThrownBy(() -> new StoredPublishedCompositions(bindings, storeWith(tampered))
                .publishedCompositionOf(attempt())).isInstanceOf(AssessmentMisconfiguredException.class)
                .hasMessageContaining("composition_sha256");

        PublicationSnapshot legacy = snapshot(null, sha256(text));
        pin(legacy.publicationId(), legacy.revision());
        assertThatThrownBy(() -> new StoredPublishedCompositions(bindings, storeWith(legacy))
                .publishedCompositionOf(attempt())).isInstanceOf(AssessmentMisconfiguredException.class);
    }

    @Test
    void aPinnedAttemptReadsTheCompositionOfItsOwnRevisionAfterANewerOne() throws NoSuchAlgorithmException {
        String firstText = fixture();
        PublicationSnapshot first = snapshot(firstText, sha256(firstText));
        PublicationSnapshot newer = new PublicationSnapshot(CHALLENGE, "draft-2", "c".repeat(40), "d".repeat(40),
                UUID.randomUUID(), sha256(firstText), "2".repeat(64), "3".repeat(64), List.of(), "8".repeat(64),
                null);
        assertThat(newer.publicationId()).isNotEqualTo(first.publicationId());
        PublicationStore store = new PublicationStore() {
            @Override
            public Optional<StoredPublication> findByOperation(String challengeId, String operationId) {
                return Optional.empty();
            }

            @Override
            public Optional<StoredPublication> findLatest(String challengeId) {
                return Optional.of(new StoredPublication("op-2", "4".repeat(64), newer, Instant.EPOCH, 2));
            }

            @Override
            public List<StoredPublication> findAll(String challengeId) {
                return List.of(new StoredPublication("op-1", "4".repeat(64), first, Instant.EPOCH, 1),
                        findLatest(challengeId).orElseThrow());
            }

            @Override
            public StoredPublication save(StoredPublication publication) {
                throw new UnsupportedOperationException("read only");
            }
        };
        pin(first.publicationId(), first.revision());

        assertThat(new StoredPublishedCompositions(bindings, store).publishedCompositionOf(attempt())).isPresent();
    }

    private static AttemptEntity attemptIn(ProvisioningStatus status) {
        return AttemptEntity.builder().id("attempt-1").provisioningStatus(status)
                .practicalChallenge(PracticalChallengeEntity.builder().id(CHALLENGE).build()).build();
    }

    @Test
    void anAttemptStillBeingProvisionedIsPairedAgainstThePublicationItsBindingWillPin()
            throws NoSuchAlgorithmException {
        String text = fixture();
        PublicationSnapshot snapshot = snapshot(text, sha256(text));
        when(bindings.findById("attempt-1")).thenReturn(Optional.empty());
        StoredPublishedCompositions reader = new StoredPublishedCompositions(bindings, storeWith(snapshot));

        PublishedComposition forPairing = reader.compositionToPairOf(attemptIn(ProvisioningStatus.PROVISIONING))
                .orElseThrow();

        assertThat(forPairing.publicationId()).isEqualTo(snapshot.publicationId());
        assertThat(forPairing.document().components()).extracting(component -> component.id())
                .containsExactly("orders", "ledger", "web");
        // The dispatch readers still see only what a binding pinned.
        assertThat(reader.publishedCompositionOf(attemptIn(ProvisioningStatus.PROVISIONING))).isEmpty();
    }

    @Test
    void aProvisionedAttemptWithoutBindingOrAChallengeWithoutPublicationHasNothingToPairAgainst()
            throws NoSuchAlgorithmException {
        String text = fixture();
        when(bindings.findById("attempt-1")).thenReturn(Optional.empty());
        StoredPublishedCompositions reader = new StoredPublishedCompositions(bindings,
                storeWith(snapshot(text, sha256(text))));

        assertThat(reader.compositionToPairOf(attemptIn(ProvisioningStatus.READY))).isEmpty();
        assertThat(reader.compositionToPairOf(attemptIn(null))).isEmpty();
        AttemptEntity otherChallenge = AttemptEntity.builder().id("attempt-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .practicalChallenge(PracticalChallengeEntity.builder().id("legacy").build()).build();
        assertThat(reader.compositionToPairOf(otherChallenge)).isEmpty();
    }

    @Test
    void aPinnedAttemptPairsAgainstItsOwnPublicationWhateverItsProvisioningStatus() throws NoSuchAlgorithmException {
        String text = fixture();
        PublicationSnapshot snapshot = snapshot(text, sha256(text));
        pin(snapshot.publicationId(), snapshot.revision());

        assertThat(new StoredPublishedCompositions(bindings, storeWith(snapshot))
                .compositionToPairOf(attemptIn(ProvisioningStatus.READY))).isPresent();
    }
}
