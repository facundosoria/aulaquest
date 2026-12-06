package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCopyOperationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Practical half of a copy: duplicates the repository in Tema 05 and, when the publication
 * revision gate is on, freezes the copied draft so it can be published. Holds no transaction.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCopyPracticalStep {
    /** Copy incidents. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeCopyPracticalStep.class);

    /** Remote code keeping an operation pending; Tema 05 copies idempotently by destination, so a retry is safe. */
    private static final String UNKNOWN_CODE = "PRACTICAL_COPY_UNAVAILABLE";

    /** Transactional copy steps. */
    private final ChallengeCopyTransactions steps;
    /** Authoritative Tema 05 transport. */
    private final GatewayPracticalChallengeClient practical;
    /** Whether practical publication requires a frozen draft. */
    private final PublicationRevisionGate publicationGate;
    /** Freezes the copied practical draft with Tema 05 before it is published. */
    private final PublicationFreezeOrchestrator freezes;

    /**
     * Copies the practical content and freezes the draft when it will be published.
     * @param operation pending operation
     * @param destination reserved destination draft
     * @return the confirmed content identity, or empty while the outcome is unknown or not yet frozen
     */
    Optional<String> copy(ChallengeCopyOperationEntity operation, ChallengeEntity destination) {
        String contentId;
        try {
            contentId = practical.copyChallenge(new PracticalChallengeCopyRequest(operation.getSourceChallengeId(),
                    operation.getDestinationChallengeId(), String.valueOf(operation.getSourceVersion()),
                    operation.getRequesterId(), operation.getDestinationCourseCohortId()),
                    operation.getOrganizationId()).challengeId().toString();
        } catch (PracticalChallengeCopyException refused) {
            if (UNKNOWN_CODE.equals(refused.getCode())) {
                return Optional.empty();
            }
            steps.fail(operation.getId(), refused.getCode());
            throw refused;
        }
        if (destination.isAutoPublish() && publicationGate.enabled() && !frozen(operation)) {
            return Optional.empty();
        }
        return Optional.of(contentId);
    }

    private boolean frozen(ChallengeCopyOperationEntity operation) {
        try {
            PublicationRevisionStatus status = freezes.freeze(operation.getDestinationChallengeId(),
                    operation.getId(), operation.getRequesterId(), operation.getOrganizationId()).status();
            return status == PublicationRevisionStatus.CONFIRMED || status == PublicationRevisionStatus.LEGACY_DRAFT;
        } catch (PublicationFreezeConflictException refused) {
            LOGGER.warn("CHALLENGE_COPY_FREEZE_REFUSED operationId={} reason={}", operation.getId(),
                    refused.getMessage());
            return false;
        }
    }
}
