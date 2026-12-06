package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The hashes that tie the code an AI returned to the text that later entered the editor. A fingerprint is the SHA-256
 * of the fragment text and a normalized fingerprint the SHA-256 of the same text of the same text without comments and with
 * whitespace collapsed (contract 08 `fingerprint_definition`, the same as llm's CodeFragments), so a paste that only changed
 * indentation or comments still matches. Hashes are compared
 * without the {@code sha256:} prefix and in lowercase, because producers write them either way.
 */
@SuppressWarnings({"PMD.CommentSize"})
public final class AiFragmentFingerprints {

    /** Prefix some producers put before a hex digest. */
    private static final String PREFIX = "sha256:";

    /** Block comments, as contract 08 defines them. */
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*[\\s\\S]*?\\*/");

    /** Line comments. */
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\n]*");

    /** Lines that are only a hash comment. */
    private static final Pattern HASH_COMMENT = Pattern.compile("(?m)^\\s*#[^\\n]*$");

    /** Runs of whitespace. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private AiFragmentFingerprints() {
    }

    /**
     * Brings a digest to the form used for comparison.
     * @param hash a digest, with or without the prefix, or null
     * @return the lowercase hex digest, or an empty text when there is none
     */
    public static String canonical(String hash) {
        if (hash == null) {
            return "";
        }
        String lowered = hash.strip().toLowerCase(Locale.ROOT);
        return lowered.startsWith(PREFIX) ? lowered.substring(PREFIX.length()) : lowered;
    }

    /**
     * Normalizes a text as contract 08 defines it: block comments, line comments and whole-line hash comments become
     * a space, runs of whitespace collapse to one space and the ends are stripped.
     * @param text the text
     * @return the normalized text
     */
    public static String normalize(String text) {
        String result = BLOCK_COMMENT.matcher(text).replaceAll(" ");
        result = LINE_COMMENT.matcher(result).replaceAll(" ");
        result = HASH_COMMENT.matcher(result).replaceAll(" ");
        return WHITESPACE.matcher(result).replaceAll(" ").strip();
    }

    /**
     * Fingerprint of a text: the SHA-256 of its UTF-8 bytes with the leading and trailing whitespace stripped.
     * @param text the text
     * @return the lowercase hex digest
     */
    public static String fingerprintOf(String text) {
        return sha256(text.strip());
    }

    /**
     * Normalized fingerprint of a text.
     * @param text the text
     * @return the lowercase hex SHA-256 of its normalized form
     */
    public static String normalizedFingerprintOf(String text) {
        return sha256(normalize(text));
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is not available", unavailable);
        }
    }
}
