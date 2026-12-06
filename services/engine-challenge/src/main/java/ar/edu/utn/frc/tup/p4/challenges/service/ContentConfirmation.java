package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Confirms first content for either type without taking over content authoring. */
@Service
@RequiredArgsConstructor
public class ContentConfirmation {
    /** Auditable HTTP fallback confirmation events. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ContentConfirmation.class);

    /** Stable identity lookup. */
    private final ChallengeAccess access;
    /** Persistent receipts in the existing schema. */
    private final PracticalContentReceiptRepository receipts;
    /** Draft academic material policy. */
    private final ChallengeEditing editing;
    /** Existing authoritative Tema 04 transport. */
    private final GatewayTheoreticalChallengeClient theoretical;
    /** Existing authoritative Tema 05 transport. */
    private final GatewayPracticalChallengeClient practical;

    /** Receives a first-content event, including late events after HTTP fallback.
     * @param event event identity
     * @param id challenge identity
     * @param type producer-owned challenge type
     */
    @Transactional
    public void record(UUID event, UUID id, ChallengeType type) {
        if (event == null || id == null) {
            throw new IllegalArgumentException("Invalid content event");
        }
        ChallengeEntity challenge = access.findForUpdate(id);
        if (challenge.getType() != type) {
            throw new IllegalArgumentException("Content event references a different challenge type");
        }
        PracticalContentReceiptEntity receipt = receipts.findById(id).orElse(null);
        if (receipt != null) {
            if (receipt.getEventId() == null) {
                receipt.attachEvent(event);
                receipts.saveAndFlush(receipt);
            } else if (!receipt.getEventId().equals(event)) {
                throw new UnprocessableChallengeEventException("Conflicting first-content notification for " + id);
            }
            return;
        }
        if (challenge.getStatus() == ChallengeStatus.DRAFT) {
            editing.confirmContent(challenge);
        }
        receipts.saveAndFlush(new PracticalContentReceiptEntity(id, event, LocalDateTime.now()));
    }

    /** Performs publication's authoritative GET inside its existing transaction.
     * @param id challenge identity
     * @return whether content is confirmed
     */
    @Transactional
    public boolean confirmTheoreticalIfAvailable(UUID id) {
        if (receipts.existsById(id)) {
            return true;
        }
        ChallengeEntity challenge = access.find(id);
        if (!theoretical.contentExists(id, challenge.getOrganizationId())) {
            return false;
        }
        recordTheoreticalConfirmation(id);
        return true;
    }

    /** Reads confirmation without network work, for short attempt transactions.
     * @param id challenge identity
     * @return whether a receipt exists
     */
    @Transactional(readOnly = true)
    public boolean isConfirmed(UUID id) {
        return receipts.existsById(id);
    }

    /** Records a separately verified theoretical GET without another network call.
     * @param id challenge identity
     */
    @Transactional
    public void recordTheoreticalConfirmation(UUID id) {
        if (receipts.existsById(id)) {
            return;
        }
        ChallengeEntity challenge = access.findForUpdate(id);
        if (receipts.existsById(id)) {
            return;
        }
        if (challenge.getType() != ChallengeType.THEORETICAL) {
            throw new IllegalArgumentException("Content query references a non-theoretical challenge");
        }
        if (challenge.getStatus() == ChallengeStatus.DRAFT) {
            editing.confirmContent(challenge);
        }
        // Content writers share the challenge lock before changing receipts.
        receipts.saveAndFlush(new PracticalContentReceiptEntity(id, null, LocalDateTime.now()));
        LOGGER.info("THEORETICAL_CONTENT_CONFIRMED_VIA_HTTP challengeId={}", id);
    }

    /** Performs practical publication GET inside its existing transaction.
     * @param id challenge identity
     * @return whether content is confirmed
     */
    @Transactional
    public boolean confirmPracticalIfAvailable(UUID id) {
        if (receipts.existsById(id)) {
            return true;
        }
        ChallengeEntity challenge = access.find(id);
        if (!practical.contentExists(id, challenge.getOrganizationId())) {
            return false;
        }
        recordPracticalConfirmation(id);
        return true;
    }

    /** Registers the receipt of a freeze-published practical challenge.
     * A confirmed freeze proves the content is persisted, so neither the receipt
     * nor the draft's content reference wait for the content event. Attaching
     * the reference keeps the freeze: the practical digest ignores it.
     * @param id challenge identity, already locked by the publishing transaction
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordFreezeConfirmation(UUID id) {
        ChallengeEntity challenge = access.findForUpdate(id);
        if (challenge.getStatus() == ChallengeStatus.DRAFT) {
            editing.confirmContent(challenge);
        }
        if (receipts.existsById(id)) {
            return;
        }
        receipts.saveAndFlush(new PracticalContentReceiptEntity(id, null, LocalDateTime.now()));
        LOGGER.info("PRACTICAL_CONTENT_CONFIRMED_VIA_FREEZE challengeId={}", id);
    }

    /** Records verified practical GET without another network call.
     * @param id challenge identity
     */
    @Transactional
    public void recordPracticalConfirmation(UUID id) {
        if (receipts.existsById(id)) {
            return;
        }
        ChallengeEntity challenge = access.findForUpdate(id);
        if (receipts.existsById(id)) {
            return;
        }
        if (challenge.getType() != ChallengeType.PRACTICAL) {
            throw new IllegalArgumentException("Content query references a non-practical challenge");
        }
        if (challenge.getStatus() == ChallengeStatus.DRAFT) {
            editing.confirmContent(challenge);
        }
        // Content writers share the challenge lock before changing receipts.
        receipts.saveAndFlush(new PracticalContentReceiptEntity(id, null, LocalDateTime.now()));
        LOGGER.info("PRACTICAL_CONTENT_CONFIRMED_VIA_HTTP challengeId={}", id);
    }
}
