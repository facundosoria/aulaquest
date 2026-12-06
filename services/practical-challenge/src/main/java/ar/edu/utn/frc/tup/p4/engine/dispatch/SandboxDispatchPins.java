package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.entities.SandboxDispatchPinEntity;
import ar.edu.utn.frc.tup.p4.repositories.SandboxDispatchPinJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;

/**
 * Keeps the content of the first dispatch of an attempt so that every later dispatch repeats it. The
 * Sandbox treats the {@code Idempotency-Key} (the attempt id) together with the hash of the content: the
 * same key and content answers with the same run, whatever its state, and the same key with different
 * content is a {@code 409 SANDBOX_IDEMPOTENCY_CONFLICT}. A retry built from the current state of the attempt
 * or of the challenge (for example a tests commit that moved after the first dispatch) would therefore be
 * rejected. The content is written <em>before</em> the first request leaves, so even a dispatch whose answer
 * was lost is repeated with what the Sandbox may already have seen.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SandboxDispatchPins {

    /**
     * Stored pins.
     */
    private final SandboxDispatchPinJpaRepository pins;

    /**
     * Runs each read-or-write in a short transaction of its own, outside any caller transaction.
     */
    private final TransactionTemplate transactions;

    /**
     * Returns the request to send: the pinned content of the attempt when there is one, otherwise the
     * given request, which becomes the pin. Two first dispatches racing for the same attempt both end up
     * with the one that was stored first.
     * @param current the request built from the current state of the attempt and its challenge
     * @return the request to send, with the pinned content
     */
    public SandboxExecutionRequest pinned(SandboxExecutionRequest current) {
        try {
            return transactions.execute(status -> readOrPin(current));
        } catch (DataIntegrityViolationException lostTheRace) {
            return transactions.execute(status -> readOrPin(current));
        }
    }

    private SandboxExecutionRequest readOrPin(SandboxExecutionRequest current) {
        Optional<SandboxDispatchPinEntity> stored = pins.findById(current.getAttemptId());
        if (stored.isEmpty()) {
            pins.saveAndFlush(SandboxDispatchPinEntity.of(current, Instant.now()));
            return current;
        }
        SandboxExecutionRequest pinned = stored.get().toRequest();
        if (!pinned.equals(current)) {
            log.warn("The content of attempt {} changed since its first dispatch to the sandbox; "
                    + "the pinned content is sent again so the idempotency key still matches",
                    current.getAttemptId());
        }
        return pinned;
    }
}
