package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The rules of the body of a retest request, apart from the use case: which fields are valid and the hash that
 * tells a repeated request from the same key used with another body.
 */
@SuppressWarnings("PMD.CommentSize")
final class RetestRequestRules {

    /** Most characters of a reason, as the grade adjustments accept them. */
    static final int MAX_REASON = 2000;

    /** Most characters of an idempotency key. */
    static final int MAX_KEY = 64;

    /** Field of the request that names the attempts. */
    private static final String ATTEMPT_IDS = "attempt_ids";

    /** Field of the request that carries the reason. */
    private static final String REASON = "reason";

    /** Field of the request that carries the idempotency key. */
    private static final String IDEMPOTENCY_KEY = "idempotency_key";

    /** Name of the limit in the params of a too-long field. */
    private static final String MAX = "max";

    private RetestRequestRules() {
    }

    /**
     * Rejects a request whose reason, key or attempts are not valid, listing every rejected field.
     * @param command the request
     * @throws RegradeValidationException if any field is rejected
     */
    static void validate(RetestRequestCommand command) {
        List<FieldIssue> issues = new ArrayList<>();
        String reason = command.reason() == null ? "" : command.reason().trim();
        if (reason.isEmpty()) {
            issues.add(new FieldIssue(REASON, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (reason.length() > MAX_REASON) {
            issues.add(new FieldIssue(REASON, PracticalErrorCode.VALIDATION_TOO_LONG, Map.of(MAX, MAX_REASON)));
        }
        String key = command.idempotencyKey();
        if (key == null || key.isBlank()) {
            issues.add(new FieldIssue(IDEMPOTENCY_KEY, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (key.length() > MAX_KEY) {
            issues.add(new FieldIssue(IDEMPOTENCY_KEY, PracticalErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX, MAX_KEY)));
        }
        if (!validAttempts(command.attemptIds())) {
            issues.add(new FieldIssue(ATTEMPT_IDS, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
        }
        if (!issues.isEmpty()) {
            throw new RegradeValidationException(issues);
        }
    }

    /**
     * The hash of the body a key stands for. The order of the named attempts does not change it.
     * @param command the request
     * @param testsSha the tests commit the batch runs against
     * @return the SHA-256 of the body, in hexadecimal
     */
    static String hashOf(RetestRequestCommand command, String testsSha) {
        String attempts = command.attemptIds() == null ? "ALL" : String.join(",", new TreeSet<>(command.attemptIds()));
        String body = attempts + "|" + command.reason().trim() + "|" + testsSha + "|" + command.effectivePolicy() + "|"
                + command.effectiveRubricMode();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required for the request hash", unavailable);
        }
    }

    private static boolean validAttempts(List<String> named) {
        return named == null || !named.isEmpty() && new HashSet<>(named).size() == named.size()
                && named.stream().noneMatch(id -> id == null || id.isBlank());
    }
}
