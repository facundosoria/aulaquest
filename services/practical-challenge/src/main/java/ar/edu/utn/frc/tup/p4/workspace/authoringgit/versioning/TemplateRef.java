package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * One branch ref and the commit it points at. Only the {@code refs/heads/}
 * namespace is part of the teacher template contract: tags and every other
 * namespace are rejected before any write.
 *
 * @param refName full ref name, such as {@code refs/heads/main}
 * @param commitSha full commit sha the ref points at
 */
public record TemplateRef(String refName, String commitSha) {

    /**
     * Sha Git uses to mean "the ref does not exist" in a push command.
     */
    public static final String ZERO_SHA = "0000000000000000000000000000000000000000";

    /** Prefix every branch ref must carry. */
    private static final String HEADS_PREFIX = "refs/heads/";

    /** Full SHA-1 or SHA-256 hexadecimal commit. */
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

    /** Characters Git prohibits in a ref name. */
    private static final String FORBIDDEN_ASCII = " ~^:?*[\\";

    /** Width of a SHA-1 commit. */
    private static final int SHA1_LENGTH = 40;

    /** Width of a SHA-256 commit. */
    private static final int SHA256_LENGTH = 64;

    /** ASCII space, the first prohibited code point. */
    private static final int ASCII_SPACE = 0x20;

    /** ASCII delete, the last prohibited single-byte control. */
    private static final int ASCII_DEL = 0x7f;

    /**
     * Validates the ref name and the sha.
     * @param refName full branch ref name
     * @param commitSha full commit sha
     */
    public TemplateRef {
        requireBranchRef(refName);
        requireCommitSha(commitSha);
    }

    /**
     * Returns the branch name without the {@code refs/heads/} prefix.
     * @return the short branch name
     */
    public String branch() {
        return refName.substring(HEADS_PREFIX.length());
    }

    /**
     * Tells whether this sha is Git's zero sha.
     * @param sha the sha to test, may be null
     * @return {@code true} when it is absent or all zeroes
     */
    public static boolean isZero(String sha) {
        return sha == null || (sha.length() == SHA1_LENGTH || sha.length() == SHA256_LENGTH)
                && sha.chars().allMatch(character -> character == '0');
    }

    /**
     * Returns the bounded SHA-256 key of a ref name, used as the primary key of
     * the ledger tables so any Git-valid name fits in a Postgres index.
     * @param refName full ref name
     * @return lowercase hexadecimal SHA-256
     */
    public static String digest(String refName) {
        if (refName == null) {
            throw new IllegalArgumentException("The ref name is required");
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(refName.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    /**
     * Requires a full branch ref name.
     * @param refName the ref name to validate
     */
    static void requireBranchRef(String refName) {
        if (refName == null || !refName.startsWith(HEADS_PREFIX)
                || refName.length() == HEADS_PREFIX.length()) {
            throw new IllegalArgumentException("The ref is not a valid refs/heads name");
        }
        String branch = refName.substring(HEADS_PREFIX.length());
        if (branch.startsWith("/") || branch.endsWith("/") || branch.contains("//")
                || branch.endsWith(".") || branch.contains("..") || branch.contains("@{")) {
            throw new IllegalArgumentException("The ref is not a valid refs/heads name");
        }
        for (int index = 0; index < branch.length(); index++) {
            char character = branch.charAt(index);
            if (character < ASCII_SPACE || character == ASCII_DEL || FORBIDDEN_ASCII.indexOf(character) >= 0) {
                throw new IllegalArgumentException("The ref contains a character Git prohibits");
            }
        }
        for (String component : branch.split("/")) {
            if (component.isEmpty() || component.startsWith(".") || component.endsWith(".lock")) {
                throw new IllegalArgumentException("The ref has an invalid component");
            }
        }
    }

    /**
     * Requires a full commit sha.
     * @param commitSha the sha to validate
     */
    static void requireCommitSha(String commitSha) {
        if (commitSha == null || !SHA.matcher(commitSha).matches()) {
            throw new IllegalArgumentException("The commit sha is not a full hexadecimal sha");
        }
    }
}
