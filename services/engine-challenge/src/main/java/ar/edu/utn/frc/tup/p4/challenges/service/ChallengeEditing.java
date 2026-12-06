package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Applies draft overwrite or published snapshot policy for every academic edit. */
@Service
@RequiredArgsConstructor
public class ChallengeEditing {
    /** Identity persistence. */
    private final ChallengeRepository challenges;
    /** Snapshot persistence. */
    private final AcademicVersions versions;
    /** Ownership and archive policy. */
    private final ChallengeAccess access;
    /** Local write validation. */
    private final DefinitionValidation validation;
    /** Clock interpreting zoneless deadlines, injectable for tests. */
    private Clock clock = Clock.systemDefaultZone();

    /** Sets the application clock that decides whether a new deadline is still ahead.
     * @param configuredClock application clock
     */
    @Autowired(required = false)
    public void setClock(Clock configuredClock) {
        if (configuredClock != null) {
            this.clock = configuredClock;
        }
    }

    /** Edits fields, rejecting stale versions even when the proposed edit is a no-op.
     * @param id challenge identity
     * @param request proposed values
     * @param editor authenticated editor
     * @return resulting challenge
     */
    @Transactional
    public ChallengeResponse update(UUID id, ChallengeUpdateRequest request, CurrentUser editor) {
        ChallengeEntity challenge = access.editable(id, editor);
        if (!request.baseVersion().equals(challenge.getCurrentVersion())) {
            throw new StaleVersionException(
                    "La edición se hizo sobre la versión " + request.baseVersion() + " pero la vigente es la "
                            + challenge.getCurrentVersion() + ": hay que recargar el desafío y volver a editar");
        }
        ChallengeVersionEntity current = versions.current(challenge);
        ChallengeSettings validated = validation.settings(
                request.settings(), AcademicVersions.definition(current).settings(), challenge.getType());
        // An edit cannot switch the assistant back on for the IDE tutorial.
        ChallengeSettings settings = challenge.isIdeTutorial() ? validated.withAiDisabled() : validated;
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime dueDate = validation.dueDate(request.dueDate(), current.getDueDate(), now);
        AcademicDefinition proposed = new AcademicDefinition(
                AcademicDefinition.plainTitle(request.title()), request.description(),
                validation.difficulty(request.difficulty()), validation.retries(request.retries()),
                validation.approvalThreshold(request.approvalThreshold(), settings), current.getContentReference(),
                dueDate, settings, validation.xpSemantics(request.settings(),
                        AcademicVersions.definition(current).xpSemantics(), settings));
        int previousVersion = current.getVersionNumber();
        boolean openingChanged = moveOpening(challenge, validation.opensAt(request.opensAt(), dueDate, now));
        ChallengeResponse response = apply(challenge, current, proposed, editor, true);
        if (openingChanged && challenge.getStatus() == ChallengeStatus.DRAFT
                && response.currentVersion() == previousVersion) {
            // An opening-only draft edit carries no academic change to version, but the single
            // snapshot still renumbers: a second editor holding the same base_version gets 409
            // instead of silently overwriting the opening date (HU06 concurrency).
            ChallengeVersionEntity renumbered =
                    versions.advance(current, AcademicVersions.definition(current));
            challenge.setCurrentVersion(renumbered.getVersionNumber());
            challenges.save(challenge);
            return ChallengeViews.challenge(challenge, renumbered);
        }
        return response;
    }

    /** Moves the opening date of a challenge, reporting whether it effectively changed.
     * @param challenge locked challenge being edited
     * @param opensAt resolved opening instant, null for an immediately open challenge
     * @return whether the stored opening date moved
     */
    private boolean moveOpening(ChallengeEntity challenge, LocalDateTime opensAt) {
        if (Objects.equals(opensAt, challenge.getOpensAt())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        boolean alreadyOpen = challenge.getStatus() == ChallengeStatus.PUBLISHED
                && (challenge.getOpensAt() == null || !challenge.getOpensAt().isAfter(now));
        if (opensAt != null && alreadyOpen) {
            throw ValidationException.invalidValue("opensAt cannot be set on a challenge that is already open",
                    "opensAt", opensAt);
        }
        challenge.setOpensAt(opensAt);
        challenge.setOpeningRetryAt(null);
        challenge.setUpdatedAt(LocalDateTime.now());
        challenges.save(challenge);
        return true;
    }

    /** Attaches first confirmed content to a draft.
     * @param challenge draft already verified by the receipt handler
     */
    @Transactional
    public void confirmContent(ChallengeEntity challenge) {
        if (challenge.getStatus() != ChallengeStatus.DRAFT) {
            throw new IllegalStateException("First content requires a draft challenge");
        }
        ChallengeVersionEntity current = versions.current(challenge);
        if (challenge.getType() == ChallengeType.THEORETICAL && current.getContentReference() != null) {
            return;
        }
        apply(challenge, current, AcademicVersions.definition(current).withContentReference(challenge.getId().toString()),
                new CurrentUser(challenge.getAuthorId(), false, challenge.getOrganizationId()), false);
    }

    private ChallengeResponse apply(ChallengeEntity challenge, ChallengeVersionEntity current,
            AcademicDefinition proposed, CurrentUser editor, boolean advanceDraftNumber) {
        Set<VersionedField> changed = proposed.changesFrom(AcademicVersions.definition(current));
        if (changed.isEmpty()) {
            return ChallengeViews.challenge(challenge, current);
        }
        LocalDateTime now = LocalDateTime.now();
        ChallengeVersionEntity saved;
        if (challenge.getStatus() == ChallengeStatus.DRAFT) {
            // Only the PUT carries base_version, so only it renumbers
            // the single draft row: a stale editor then gets a 409.
            saved = advanceDraftNumber
                    ? versions.advance(current, proposed)
                    : versions.overwrite(current, proposed);
            challenge.setCurrentVersion(saved.getVersionNumber());
        } else {
            saved = versions.next(current, proposed, changed, editor.id(), now);
            challenge.setCurrentVersion(saved.getVersionNumber());
        }
        challenge.setUpdatedAt(now);
        challenges.save(challenge);
        return ChallengeViews.challenge(challenge, saved);
    }
}
