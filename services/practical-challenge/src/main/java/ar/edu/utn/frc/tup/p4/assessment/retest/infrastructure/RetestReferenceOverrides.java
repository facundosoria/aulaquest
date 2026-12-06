package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeReferenceOverrides;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Keeps the bug-fixing references of a retest run in {@code attempt_regrade_references}, through the repository of
 * the retest. The re-correction runners and the handler of the sandbox answer see only the port.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class RetestReferenceOverrides implements RegradeReferenceOverrides {

    /** Persistence of the retests. */
    private final RetestRepository retests;

    /**
     * Creates the store.
     * @param retestRepository persistence of the retests
     */
    public RetestReferenceOverrides(RetestRepository retestRepository) {
        this.retests = retestRepository;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recordBugFix(UUID regradeId, BugFixEvaluationReferences references) {
        retests.insertBugFixReferences(regradeId, references);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recordRefactoring(UUID regradeId, RefactoringEvaluationReferences references) {
        retests.insertRefactoringReferences(regradeId, references);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<RefactoringEvaluationReferences> refactoringOf(UUID regradeId) {
        return retests.findRefactoringReferences(regradeId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recordProfile(UUID regradeId, UUID evaluationProfileId) {
        retests.insertProfile(regradeId, evaluationProfileId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<UUID> profileOf(UUID regradeId) {
        return retests.findProfile(regradeId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<BugFixEvaluationReferences> bugFixOf(UUID regradeId) {
        return retests.findBugFixReferences(regradeId);
    }
}
