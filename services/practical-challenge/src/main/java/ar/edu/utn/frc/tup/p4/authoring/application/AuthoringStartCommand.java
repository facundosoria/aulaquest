package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** @param challengeId the challenge id
 * @param teacherId the professor id from the gateway
 * @param idempotencyKey the idempotency key of the request
 * @param instruction the professor instruction
 * @param clientBaseRevision the revision the front saw
 * @param draftFiles the complete unsaved draft or null */
public record AuthoringStartCommand(String challengeId, String teacherId, String idempotencyKey,
        String instruction, String clientBaseRevision, List<DraftFile> draftFiles) {

    /** Largest accepted idempotency key length, matching the column. */
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 200;

    /**
     * Freezes a supplied draft list without rejecting null entries, which stay
     * a controlled invalid request instead of an unexplained copy failure.
     */
    public AuthoringStartCommand {
        if (draftFiles != null) {
            draftFiles = Collections.unmodifiableList(new ArrayList<>(draftFiles));
        }
    }

    /**
     * Creates a command without a draft, preserving the legacy callers.
     * @param suppliedChallengeId the challenge id
     * @param suppliedTeacherId the professor id from the gateway
     * @param suppliedIdempotencyKey the idempotency key of the request
     * @param suppliedInstruction the professor instruction
     * @param suppliedClientBaseRevision the revision the front saw
     */
    public AuthoringStartCommand(String suppliedChallengeId, String suppliedTeacherId,
            String suppliedIdempotencyKey, String suppliedInstruction, String suppliedClientBaseRevision) {
        this(suppliedChallengeId, suppliedTeacherId, suppliedIdempotencyKey, suppliedInstruction,
                suppliedClientBaseRevision, null);
    }

    /**
     * Validates the request fields at the start boundary.
     */
    public void requireRequest() {
        if (idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new AuthoringException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_AUTHORING_REQUEST_INVALID,
                    "A valid Idempotency-Key header is required");
        }
        if (instruction == null || instruction.isBlank()) {
            throw new AuthoringException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_AUTHORING_REQUEST_INVALID,
                    "The instruction is required");
        }
    }

    /**
     * One file of the complete unsaved draft.
     * @param path repository relative path
     * @param content exact UTF-8 content, including empty files
     */
    public record DraftFile(String path, String content) {
    }
}
