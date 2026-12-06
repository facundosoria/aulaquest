package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Reads the delivery head of an attempt from the provider, telling an empty delivery from a failed read. The
 * starter commit the workspace was created with is not a delivery, so it reads as empty. Never call it while an
 * attempt row is locked: it reaches the provider.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class DeliveryHeadReader {

    /** Reads the head of the delivery branch. */
    private final AttemptBranchHeadResolver heads;

    /** The starter commit of each attempt branch. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /**
     * Creates the reader.
     * @param headResolver reads the head of the delivery branch
     * @param bindingRepository the starter commit of each attempt branch
     */
    public DeliveryHeadReader(AttemptBranchHeadResolver headResolver,
            AttemptTemplateBindingJpaRepository bindingRepository) {
        this.heads = headResolver;
        this.bindings = bindingRepository;
    }

    /**
     * Reads the delivered head.
     * @param attemptId the attempt
     * @return the head, empty when the branch holds nothing beyond its starter commit
     * @throws DeliveryHeadUnavailableException when the provider could not be read
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public Optional<String> read(String attemptId) {
        Optional<String> head;
        try {
            head = heads.resolveHead(attemptId);
        } catch (RuntimeException failure) {
            log.error("Head of attempt {} could not be read ({})", attemptId, failure.getClass().getSimpleName());
            throw new DeliveryHeadUnavailableException(failure);
        }
        return head.filter(sha -> !isBase(attemptId, sha));
    }

    /**
     * Tells whether a commit is the starter commit of the attempt branch.
     * @param attemptId the attempt
     * @param sha the commit
     * @return true for the starter commit
     */
    public boolean isBase(String attemptId, String sha) {
        return bindings.findById(attemptId).map(AttemptTemplateBindingEntity::getWorkspaceCommitSha)
                .filter(sha::equals).isPresent();
    }

    /** The provider could not be read; nothing may be decided from it. */
    public static final class DeliveryHeadUnavailableException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        DeliveryHeadUnavailableException(Throwable cause) {
            super(cause);
        }
    }
}
