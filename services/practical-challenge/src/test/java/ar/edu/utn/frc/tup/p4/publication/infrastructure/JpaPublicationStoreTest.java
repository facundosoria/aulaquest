package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.DuplicatePublicationException;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.FrozenComponent;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class JpaPublicationStoreTest {

    @Autowired
    private PublicationRepository repository;

    @Autowired
    private EntityManager entityManager;

    private JpaPublicationStore store;

    @BeforeEach
    void setUp() {
        store = new JpaPublicationStore(repository);
    }

    private static StoredPublication publication(String challenge, String operation) {
        FrozenComponent api = new FrozenComponent("api", "spring-boot", "java-21", "sha256:" + "d".repeat(64),
                "BACKEND", ".", "org/template", "e".repeat(40));
        FrozenComponent web = new FrozenComponent("web", "angular", "node-22", "sha256:" + "f".repeat(64),
                "FRONTEND", "web", null, null);
        PublicationSnapshot snapshot = new PublicationSnapshot(challenge, "draft-1", "a".repeat(40), "b".repeat(40),
                UUID.fromString("00000000-0000-0000-0000-000000000001"), "1".repeat(64), "2".repeat(64),
                "3".repeat(64), List.of(api, web), "9".repeat(64), "{\"composition_version\": 2}\n");
        return new StoredPublication(operation, "4".repeat(64), snapshot, Instant.parse("2026-10-27T00:00:00Z"));
    }

    @Test
    void roundTripsTheSnapshotWithItsComponentsInOrder() {
        StoredPublication saved = store.save(publication("challenge-1", "op-1"));
        entityManager.flush();
        entityManager.clear();

        StoredPublication found = store.findLatest("challenge-1").orElseThrow();

        assertThat(found).isEqualTo(saved);
        assertThat(found.snapshot().components()).extracting(FrozenComponent::id).containsExactly("api", "web");
        assertThat(found.snapshot().components().get(1).templateCommitSha()).isNull();
        assertThat(found.snapshot().compositionJson()).isEqualTo("{\"composition_version\": 2}\n");
    }

    @Test
    void roundTripsTheDeclaredComponentsAndKeepsAnUnknownSetNull() {
        PublicationSnapshot base = publication("challenge-1", "op-1").snapshot();
        PublicationSnapshot declared = new PublicationSnapshot(base.challengeId(), base.draftRevision(),
                base.mainSha(), base.testsSha(), base.ledgerVersionId(), base.compositionSha256(),
                base.compositionCanonicalSha256(), base.evaluationSha256(), base.components(), base.revision(),
                base.compositionJson(), List.of("api", "web"));
        store.save(new StoredPublication("op-1", "4".repeat(64), declared, Instant.parse("2026-10-27T00:00:00Z")));
        store.save(publication("challenge-2", "op-2"));
        entityManager.flush();
        entityManager.clear();

        assertThat(store.findLatest("challenge-1").orElseThrow().snapshot().declaredComponents())
                .containsExactly("api", "web");
        assertThat(store.findLatest("challenge-2").orElseThrow().snapshot().declaredComponents()).isNull();
    }

    @Test
    void findsByOperationOnlyForTheSameChallenge() {
        store.save(publication("challenge-1", "op-1"));
        entityManager.flush();

        assertThat(store.findByOperation("challenge-1", "op-1")).isPresent();
        assertThat(store.findByOperation("challenge-2", "op-1")).isEmpty();
        assertThat(store.findByOperation("challenge-1", "op-2")).isEmpty();
    }

    @Test
    void aSecondPublicationForTheSameChallengeIsDuplicate() {
        store.save(publication("challenge-1", "op-1"));

        assertThatThrownBy(() -> store.save(publication("challenge-1", "op-2")))
                .isInstanceOf(DuplicatePublicationException.class);
    }

    @Test
    void theSameOperationCanPublishOtherChallenges() {
        store.save(publication("challenge-1", "op-1"));

        assertThat(store.save(publication("challenge-2", "op-1")).snapshot().challengeId()).isEqualTo("challenge-2");
    }
}
