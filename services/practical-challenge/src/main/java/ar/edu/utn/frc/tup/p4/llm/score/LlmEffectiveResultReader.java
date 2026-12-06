package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.LlmResultDisposition;
import ar.edu.utn.frc.tup.p4.repositories.LlmCorrectionJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;

/** Reads accepted state with terminal precedence, including legacy rows. */
@Service
@RequiredArgsConstructor
public class LlmEffectiveResultReader {
    /** Terminal states cannot return to a deferred state. */
    private static final Set<LlmCorrectionStatus> TERMINAL = Set.of(
            LlmCorrectionStatus.DONE, LlmCorrectionStatus.ERROR, LlmCorrectionStatus.NOT_EVALUATED);
    /** Result audit store. */
    private final LlmCorrectionJpaRepository corrections;

    /**
     * Reads the effective result without letting audit-only events replace it.
     * @param attemptId attempt identifier
     * @return accepted terminal result or newest accepted nonterminal result
     */
    @Transactional(readOnly = true)
    public Optional<LlmCorrectionEntity> find(String attemptId) {
        return corrections.findFirstByAttemptIdAndDispositionAndStatusInOrderByResponseDatetimeDesc(
                attemptId, LlmResultDisposition.APPLIED, TERMINAL)
                .or(() -> corrections.findFirstByAttemptIdAndDispositionOrderByResponseDatetimeDesc(
                        attemptId, LlmResultDisposition.APPLIED));
    }
}
