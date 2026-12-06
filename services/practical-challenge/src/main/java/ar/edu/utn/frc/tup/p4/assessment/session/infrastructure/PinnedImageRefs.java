package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import java.util.regex.Pattern;

/**
 * The one definition of a container image pinned by digest, the only form the assessment stacks accept:
 * a Docker repository name, {@code @}, and {@code sha256:} followed by 64 lowercase hex digits. The challenge
 * exchange validates a toolchain with it, and the practical environment answer reports a toolchain as ready
 * with the same rule, so the two can never disagree about what a usable image is.
 */
@SuppressWarnings("PMD.CommentSize")
public final class PinnedImageRefs {

    /** A Docker repository name, {@code @}, and a SHA-256 digest. */
    private static final Pattern REPOSITORY_DIGEST = Pattern.compile(
            "^[a-z0-9]+(?:(?:\\.|_|__|-+)[a-z0-9]+)*(?:/[a-z0-9]+(?:(?:\\.|_|__|-+)[a-z0-9]+)*)*"
                    + "@sha256:[0-9a-f]{64}$");

    private PinnedImageRefs() {
    }

    /**
     * Tells whether a value is a repository pinned by digest. A tag, uppercase, a bare digest or any shell
     * character is refused.
     * @param candidate the value to check, possibly null
     * @return true when the value is {@code <repository>@sha256:<64 hex>}
     */
    public static boolean isRepositoryDigest(String candidate) {
        return candidate != null && REPOSITORY_DIGEST.matcher(candidate).matches();
    }
}
