package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.model.DraftRevision;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengePublicationRevisionRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single publication check shared by the manual, reconciliation and content-event paths.
 * It only touches the local journal, so it is safe inside the publication row lock: it never
 * reaches the network and it never records a freeze itself. When disabled it changes nothing.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PublicationRevisionGate {
    /** Freeze states that allow a draft with the same digest to be published. */
    private static final Set<PublicationRevisionStatus> PUBLISHING =
            EnumSet.of(PublicationRevisionStatus.CONFIRMED, PublicationRevisionStatus.LEGACY_DRAFT);
    /** States meaning Tema 05 may hold a publication for the challenge, so an unpinned one is ambiguous. */
    private static final Set<PublicationRevisionStatus> PRACTICAL_MAY_HOLD = EnumSet.of(
            PublicationRevisionStatus.FROZEN_PENDING, PublicationRevisionStatus.CONFIRMED,
            PublicationRevisionStatus.SUPERSEDED);
    /** A digest that publishes has exactly one live row; zero is unfrozen and more is ambiguous. */
    private static final int ONE_LIVE_ROW = 1;

    /** Activation settings. */
    private final PublicationRevisionProperties properties;
    /** Freeze journal. */
    private final ChallengePublicationRevisionRepository revisions;
    /** Application clock. */
    private final Clock clock;

    /** Tells whether the gate applies.
     * @return true when practical publication requires a confirmed freeze
     */
    public boolean enabled() {
        return properties.enabled();
    }

    /** Requires the one freeze recorded for exactly the draft being published.
     * "Not frozen yet" is an expected answer that the content-event and reconciliation paths catch and
     * turn into "stay a draft", so it must not mark their transaction rollback-only: their commit would
     * then fail with {@code UnexpectedRollbackException} and redeliver the event forever.
     * @param challenge locked challenge
     * @param version current draft version
     * @return the CONFIRMED or LEGACY_DRAFT row for the draft digest; empty when the gate does not apply
     * @throws IncompleteChallengeException when the gate applies and no single freeze matches the draft
     */
    @Transactional(readOnly = true, noRollbackFor = IncompleteChallengeException.class)
    public Optional<PublicationJournal> requireFrozen(ChallengeEntity challenge, ChallengeVersionEntity version) {
        if (!enabled() || challenge.getType() != ChallengeType.PRACTICAL) {
            return Optional.empty();
        }
        String current = DraftRevision.ofPractical(challenge.getId(), AcademicVersions.definition(version));
        List<ChallengePublicationRevisionEntity> rows =
                revisions.findByChallengeIdAndDraftRevisionAndStatusIn(challenge.getId(), current, PUBLISHING);
        if (rows.size() != ONE_LIVE_ROW) {
            throw new IncompleteChallengeException(IncompleteChallengeException.PRACTICAL_PUBLICATION_NOT_FROZEN,
                    "Practical publication has not been frozen with Tema 05");
        }
        return Optional.of(PublicationJournal.of(rows.get(0)));
    }

    /** Pins the freeze the challenge is being published with, inside the publishing transaction,
     * so a rollback of the publication also drops the pin.
     * @param frozen row returned by {@link #requireFrozen}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void pin(PublicationJournal frozen) {
        ChallengePublicationRevisionEntity row = revisions.findById(frozen.id()).orElseThrow();
        if (row.getPublishedAt() == null) {
            row.setPublishedAt(LocalDateTime.now(clock));
            revisions.save(row);
        }
    }

    /** Tells whether a published challenge carries a publication attempts may rely on.
     * @param challenge published challenge
     * @return false only when the gate applies to a practical challenge whose publication is ambiguous
     */
    @Transactional(readOnly = true)
    public boolean isPublicationUsable(ChallengeEntity challenge) {
        return resolve(challenge).usable();
    }

    /** Finds the freeze a new attempt on a published challenge relies on: the row it was published with.
     * @param challenge published challenge
     * @return the pinned row, or the single confirmed freeze of a challenge published while the gate was
     *     disabled; empty when the gate does not apply or Tema 05 holds no publication for the challenge
     */
    @Transactional(readOnly = true)
    public Optional<ChallengePublicationRevisionEntity> usableFreeze(ChallengeEntity challenge) {
        return Optional.ofNullable(resolve(challenge).freeze());
    }

    private Resolution resolve(ChallengeEntity challenge) {
        if (!enabled() || challenge.getType() != ChallengeType.PRACTICAL) {
            return new Resolution(true, null);
        }
        Optional<ChallengePublicationRevisionEntity> pinned =
                revisions.findByChallengeIdAndPublishedAtIsNotNull(challenge.getId());
        if (pinned.isPresent()) {
            return new Resolution(true, pinned.get());
        }
        // Published while the gate was disabled. Usable under the legacy contract when Tema 05 cannot
        // hold a publication Motor never pinned. When the only publication Tema 05 may hold is a single
        // confirmed freeze, that freeze is the identity to echo; anything else leaves it unknown.
        List<ChallengePublicationRevisionEntity> mayHold =
                revisions.findByChallengeIdAndStatusIn(challenge.getId(), PRACTICAL_MAY_HOLD);
        if (mayHold.isEmpty()) {
            return new Resolution(true, null);
        }
        ChallengePublicationRevisionEntity only = mayHold.get(0);
        boolean singleConfirmed = mayHold.size() == ONE_LIVE_ROW
                && only.getStatus() == PublicationRevisionStatus.CONFIRMED;
        return singleConfirmed ? new Resolution(true, only) : new Resolution(false, null);
    }

    /**
     * What an attempt may rely on.
     * @param usable whether attempts may open
     * @param freeze pinned row, or null when none applies
     */
    private record Resolution(boolean usable, ChallengePublicationRevisionEntity freeze) {
    }
}
