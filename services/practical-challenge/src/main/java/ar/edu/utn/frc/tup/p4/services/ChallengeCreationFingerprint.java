package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Fingerprint of a practical challenge creation request, so a replay with the same challenge id can be told apart
 * from a different body. It covers every field the caller sends, normalized (trimmed text, line endings, sorted
 * technologies) so cosmetic differences do not count; it is computed before any field is resolved or defaulted.
 */
@SuppressWarnings("PMD.CommentSize")
final class ChallengeCreationFingerprint {

    /** Separates the canonical fields, a control character no field is expected to contain. */
    private static final char SEPARATOR = '\u001F';

    /** Static helpers only. */
    private ChallengeCreationFingerprint() {
    }

    /**
     * Whether the request carries challenge data. A bare Motor hand-off (challenge id and course) carries none, so
     * it is never fingerprinted and its replay is answered as before.
     * @param request the creation request
     * @return true when title, statement or difficulty is present
     */
    static boolean carriesChallengeData(PracticalChallengeRequest request) {
        return request.getTitle() != null || request.getStatement() != null || request.getDifficulty() != null;
    }

    /**
     * Computes the SHA-256 fingerprint of the request as sent.
     * @param request the creation request, before any field is resolved
     * @return the lowercase hex digest
     */
    static String of(PracticalChallengeRequest request) {
        StringBuilder canonical = new StringBuilder();
        append(canonical, text(request.getTitle()));
        append(canonical, text(request.getStatement()));
        append(canonical, name(request.getDifficulty()));
        append(canonical, name(request.getType()));
        append(canonical, name(request.getLanguage()));
        append(canonical, name(request.getFrontendKind()));
        append(canonical, text(request.getCourseId()));
        append(canonical, text(request.getCourseCohortId()));
        append(canonical, request.getCompositionVersion() == null ? null : request.getCompositionVersion().toString());
        append(canonical, name(request.getExecutionFunction()));
        append(canonical, technologies(request.getTechnologies()));
        append(canonical, name(request.getPersistenceKind()));
        append(canonical, text(request.getStackId()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }

    private static void append(StringBuilder canonical, String value) {
        canonical.append(value == null ? "\u0000" : value).append(SEPARATOR);
    }

    private static String text(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.replace("\r\n", "\n").strip();
        return normalized.isEmpty() ? null : normalized;
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static String technologies(List<String> ids) {
        if (ids == null) {
            return null;
        }
        return String.join(",", ids.stream().filter(Objects::nonNull).map(String::strip).sorted().toList());
    }
}
