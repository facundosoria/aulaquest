package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Reconciles theoretical corrections from Tema 04 before marking
 * an overdue attempt as expired.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TheoreticalCorrectionReconciler {

    /** Logger for reconciliation operations. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TheoreticalCorrectionReconciler.class);

    /** Query port for remote theoretical corrections. */
    private final TheoreticalAttemptFactReader factReader;
    /** Transition operations to apply received corrections. */
    private final AttemptFactTransitions factTransitions;

    /**
     * Creates the reconciler with optional theoretical reader and transitions.
     *
     * @param reader optional theoretical fact reader
     * @param transitions optional transactional fact transitions
     */
    @Autowired
    public TheoreticalCorrectionReconciler(
            @Autowired(required = false) TheoreticalAttemptFactReader reader,
            @Autowired(required = false) AttemptFactTransitions transitions) {
        this.factReader = reader;
        this.factTransitions = transitions;
    }

    /**
     * Attempts to retrieve and apply a pending theoretical correction from T04.
     *
     * @param attemptId identifier of the attempt awaiting correction
     * @param finalizationPending whether the timeout submission still needs confirmation
     * @return true if a correction was applied, or a rectified grade must wait for CHALLENGE_CORRECTED;
     *     false when the attempt may expire
     */
    public boolean tryRecoverCorrection(UUID attemptId, boolean finalizationPending) {
        if (factReader == null || factTransitions == null) {
            return false;
        }
        try {
            if (finalizationPending) {
                var submitted = factReader.findSubmission(attemptId);
                if (submitted.isEmpty()) {
                    return false;
                }
                UUID finalizationId = UUID.nameUUIDFromBytes(
                        ("motor-theoretical-sweep-finalized:" + attemptId + ":" + submitted.get())
                                .getBytes(StandardCharsets.UTF_8));
                factTransitions.applyFinalization(finalizationId, attemptId, submitted.get(), ChallengeType.THEORETICAL);
            }
            Optional<CorrectionFact> correction = factReader.findCorrection(attemptId);
            if (correction.isPresent() && correction.get().rectified()) {
                // A rectified grade is not the first grade (G04-Motor v0.5, section 7); Kafka delivers it.
                LOGGER.info("RECONCILIACION_PREVIA_VENCIMIENTO_ESPERA_PRIMERA_NOTA intentoId={} revision={}",
                        attemptId, correction.get().gradeRevision());
                return true;
            }
            if (correction.isPresent()) {
                UUID deterministicEventId = UUID.nameUUIDFromBytes(
                        ("motor-theoretical-sweep-pre-expiry:" + attemptId).getBytes(StandardCharsets.UTF_8));
                factTransitions.correctAttempt(deterministicEventId, attemptId, correction.get(), ChallengeType.THEORETICAL);
                LOGGER.info("RECONCILIACION_PREVIA_VENCIMIENTO_EXITOSA intentoId={} estado={}",
                        attemptId, correction.get().status());
                return true;
            }
        } catch (Exception ex) {
            LOGGER.warn("ERROR_CONSULTANDO_CORRECCION_PREVIA_VENCIMIENTO intentoId={} fallback=expirar", attemptId, ex);
        }
        return false;
    }

    /**
     * Whether Tema 04 holds the submission for a professor, so the short automatic timeout must not
     * close it: the theoretical correction deadline of the expiration sweep still applies.
     *
     * <p>A failed read keeps the attempt waiting for the next run instead of closing it: an attempt
     * a professor is correcting must not expire because Tema 04 was briefly unreachable.</p>
     *
     * @param attemptId identifier of the attempt awaiting correction
     * @return true when the attempt waits for a professor or Tema 04 could not answer
     */
    public boolean awaitsManualCorrection(UUID attemptId) {
        if (factReader == null) {
            return false;
        }
        try {
            boolean awaiting = factReader.isAwaitingManualCorrection(attemptId);
            if (awaiting) {
                LOGGER.info("AUTO_EVALUATION_TIMEOUT_SKIPPED_MANUAL intentoId={}", attemptId);
            }
            return awaiting;
        } catch (RuntimeException ex) {
            LOGGER.warn("ERROR_CONSULTANDO_CORRECCION_MANUAL intentoId={} fallback=esperar", attemptId, ex);
            return true;
        }
    }
}
