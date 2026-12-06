package ar.edu.utn.frc.tup.p4.publication.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The publication identity depends on the challenge and the frozen content, never on the operation. */
class PublicationSnapshotTest {

    @Test
    void theIdentityIsStableForTheSameChallengeAndRevision() {
        assertThat(snapshot("challenge-1", "r".repeat(64)).publicationId())
                .isEqualTo(snapshot("challenge-1", "r".repeat(64)).publicationId());
    }

    @Test
    void theIdentityChangesWithTheChallengeOrTheRevision() {
        UUID base = snapshot("challenge-1", "r".repeat(64)).publicationId();

        assertThat(snapshot("challenge-2", "r".repeat(64)).publicationId()).isNotEqualTo(base);
        assertThat(snapshot("challenge-1", "s".repeat(64)).publicationId()).isNotEqualTo(base);
    }

    @Test
    void theIdentityIsTheDocumentedNameBasedUuidSoOtherServicesCanRecomputeIt() {
        // MD5("challenge-1:" + 64 x "r") = 5689a5d1d7e5eda566a0d2ac3165c359, then version 3 and the RFC 4122 variant.
        UUID identity = snapshot("challenge-1", "r".repeat(64)).publicationId();

        assertThat(identity).hasToString("5689a5d1-d7e5-3da5-a6a0-d2ac3165c359");
        assertThat(identity.version()).isEqualTo(3);
        assertThat(identity.variant()).isEqualTo(2);
    }

    @Test
    void theFrozenCompositionTextNeverChangesTheIdentity() {
        PublicationSnapshot bare = snapshot("challenge-1", "r".repeat(64));
        PublicationSnapshot withText = new PublicationSnapshot(bare.challengeId(), bare.draftRevision(), bare.mainSha(),
                bare.testsSha(), bare.ledgerVersionId(), bare.compositionSha256(), bare.compositionCanonicalSha256(),
                bare.evaluationSha256(), bare.components(), bare.revision(), "{}");

        assertThat(withText.publicationId()).isEqualTo(bare.publicationId());
        assertThat(bare.compositionJson()).isNull();
    }

    private static PublicationSnapshot snapshot(String challengeId, String revision) {
        return new PublicationSnapshot(challengeId, "draft-1", "a".repeat(40), "b".repeat(40), UUID.randomUUID(),
                "d".repeat(64), "e".repeat(64), "f".repeat(64), List.of(), revision);
    }
}
