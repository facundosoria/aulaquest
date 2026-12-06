package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.model.DraftRevision;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengePublicationRevisionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Fail-closed publication gate: exactly one freeze for the current draft, attempts on the pinned row only. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class PublicationRevisionGateTest {

    private static final UUID CHALLENGE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final Set<PublicationRevisionStatus> PUBLISHING =
            EnumSet.of(PublicationRevisionStatus.CONFIRMED, PublicationRevisionStatus.LEGACY_DRAFT);
    private static final Set<PublicationRevisionStatus> PRACTICAL_MAY_HOLD = EnumSet.of(
            PublicationRevisionStatus.FROZEN_PENDING, PublicationRevisionStatus.CONFIRMED,
            PublicationRevisionStatus.SUPERSEDED);

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T12:00:00Z"), ZoneOffset.UTC);

    @Mock
    private ChallengePublicationRevisionRepository revisions;

    private static ChallengeEntity challenge(ChallengeType type) {
        return ChallengeEntity.builder().id(CHALLENGE).type(type).build();
    }

    private static ChallengeVersionEntity version(String title) {
        return ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(CHALLENGE).versionNumber(1)
                .title(title).description("statement").difficulty(ChallengeDifficulty.BASIC).retries(2)
                .approvalThreshold(60).contentReference("ref").build();
    }

    private static String digest(ChallengeVersionEntity version) {
        return DraftRevision.ofPractical(CHALLENGE, AcademicVersions.definition(version));
    }

    private static ChallengePublicationRevisionEntity confirmed(ChallengeVersionEntity frozen) {
        return ChallengePublicationRevisionEntity.builder().id(UUID.randomUUID()).challengeId(CHALLENGE)
                .operationId(UUID.randomUUID()).status(PublicationRevisionStatus.CONFIRMED)
                .draftRevision(digest(frozen)).publicationId(UUID.randomUUID().toString()).practicalRevision("rev-1")
                .createdAt(LocalDateTime.now()).confirmedAt(LocalDateTime.now()).build();
    }

    private PublicationRevisionGate gate(boolean enabled) {
        return new PublicationRevisionGate(new PublicationRevisionProperties(enabled), revisions, CLOCK);
    }

    @Test
    @DisplayName("a disabled gate keeps legacy behavior and never reads the journal")
    void disabledGateDoesNothing() {
        PublicationRevisionGate gate = gate(false);

        assertThat(gate.enabled()).isFalse();
        assertThat(gate.requireFrozen(challenge(ChallengeType.PRACTICAL), version("A"))).isEmpty();
        assertThat(gate.isPublicationUsable(challenge(ChallengeType.PRACTICAL))).isTrue();
        assertThat(gate.usableFreeze(challenge(ChallengeType.PRACTICAL))).isEmpty();
        verifyNoInteractions(revisions);
    }

    @Test
    @DisplayName("an enabled gate ignores theoretical challenges")
    void enabledGateIgnoresTheoretical() {
        assertThat(gate(true).requireFrozen(challenge(ChallengeType.THEORETICAL), version("A"))).isEmpty();
        assertThat(gate(true).isPublicationUsable(challenge(ChallengeType.THEORETICAL))).isTrue();
        verifyNoInteractions(revisions);
    }

    @Test
    @DisplayName("an enabled gate refuses a practical draft with no freeze for its exact digest")
    void enabledGateFailsClosedWithoutFreeze() {
        ChallengeVersionEntity draft = version("New title");
        when(revisions.findByChallengeIdAndDraftRevisionAndStatusIn(CHALLENGE, digest(draft), PUBLISHING))
                .thenReturn(List.of());

        assertThatThrownBy(() -> gate(true).requireFrozen(challenge(ChallengeType.PRACTICAL), draft))
                .isInstanceOf(IncompleteChallengeException.class)
                .hasMessage("Practical publication has not been frozen with Tema 05");
    }

    @Test
    @DisplayName("an enabled gate returns the one freeze recorded for exactly the current draft")
    void enabledGateReturnsMatchingFreeze() {
        ChallengeVersionEntity draft = version("A");
        ChallengePublicationRevisionEntity row = confirmed(draft);
        when(revisions.findByChallengeIdAndDraftRevisionAndStatusIn(CHALLENGE, digest(draft), PUBLISHING))
                .thenReturn(List.of(row));

        assertThat(gate(true).requireFrozen(challenge(ChallengeType.PRACTICAL), draft))
                .map(PublicationJournal::id).contains(row.getId());
    }

    @Test
    @DisplayName("an enabled gate refuses an ambiguous digest instead of picking one freeze arbitrarily")
    void enabledGateRefusesAmbiguousDigest() {
        ChallengeVersionEntity draft = version("A");
        when(revisions.findByChallengeIdAndDraftRevisionAndStatusIn(CHALLENGE, digest(draft), PUBLISHING))
                .thenReturn(List.of(confirmed(draft), confirmed(draft)));

        assertThatThrownBy(() -> gate(true).requireFrozen(challenge(ChallengeType.PRACTICAL), draft))
                .isInstanceOf(IncompleteChallengeException.class);
    }

    @Test
    @DisplayName("a new attempt relies only on the row the challenge was published with")
    void attemptsUseThePinnedRow() {
        ChallengePublicationRevisionEntity pinned = confirmed(version("A"));
        pinned.setPublishedAt(LocalDateTime.now());
        when(revisions.findByChallengeIdAndPublishedAtIsNotNull(CHALLENGE)).thenReturn(Optional.of(pinned));

        assertThat(gate(true).usableFreeze(challenge(ChallengeType.PRACTICAL))).contains(pinned);
        assertThat(gate(true).isPublicationUsable(challenge(ChallengeType.PRACTICAL))).isTrue();
    }

    @Test
    @DisplayName("pinning stamps the publication time from the injected clock")
    void pinUsesTheInjectedClock() {
        ChallengePublicationRevisionEntity row = confirmed(version("A"));
        when(revisions.findById(row.getId())).thenReturn(Optional.of(row));

        gate(true).pin(PublicationJournal.of(row));

        assertThat(row.getPublishedAt()).isEqualTo(LocalDateTime.now(CLOCK));
        verify(revisions).save(row);
    }

    @Test
    @DisplayName("a challenge published while the gate was off opens attempts unless Tema 05 may hold a publication")
    void unpinnedPublicationIsLegacyOnlyWhenUnambiguous() {
        when(revisions.findByChallengeIdAndPublishedAtIsNotNull(CHALLENGE)).thenReturn(Optional.empty());
        when(revisions.findByChallengeIdAndStatusIn(CHALLENGE, PRACTICAL_MAY_HOLD)).thenReturn(List.of());

        assertThat(gate(true).isPublicationUsable(challenge(ChallengeType.PRACTICAL))).isTrue();
        assertThat(gate(true).usableFreeze(challenge(ChallengeType.PRACTICAL))).isEmpty();

        ChallengePublicationRevisionEntity pending = confirmed(version("A"));
        pending.setStatus(PublicationRevisionStatus.FROZEN_PENDING);
        when(revisions.findByChallengeIdAndStatusIn(CHALLENGE, PRACTICAL_MAY_HOLD)).thenReturn(List.of(pending));
        assertThat(gate(true).isPublicationUsable(challenge(ChallengeType.PRACTICAL))).isFalse();
    }

    @Test
    @DisplayName("a challenge published while the gate was off relies on its single confirmed freeze, never on one of several")
    void unpinnedPublicationUsesItsOnlyConfirmedFreeze() {
        ChallengePublicationRevisionEntity only = confirmed(version("A"));
        when(revisions.findByChallengeIdAndPublishedAtIsNotNull(CHALLENGE)).thenReturn(Optional.empty());
        when(revisions.findByChallengeIdAndStatusIn(CHALLENGE, PRACTICAL_MAY_HOLD)).thenReturn(List.of(only));

        assertThat(gate(true).isPublicationUsable(challenge(ChallengeType.PRACTICAL))).isTrue();
        assertThat(gate(true).usableFreeze(challenge(ChallengeType.PRACTICAL))).contains(only);

        ChallengePublicationRevisionEntity superseded = confirmed(version("B"));
        superseded.setStatus(PublicationRevisionStatus.SUPERSEDED);
        when(revisions.findByChallengeIdAndStatusIn(CHALLENGE, PRACTICAL_MAY_HOLD))
                .thenReturn(List.of(only, superseded));
        assertThat(gate(true).isPublicationUsable(challenge(ChallengeType.PRACTICAL))).isFalse();
        assertThat(gate(true).usableFreeze(challenge(ChallengeType.PRACTICAL))).isEmpty();
    }
}
