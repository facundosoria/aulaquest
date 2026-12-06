package ar.edu.utn.frc.tup.p4.community.integration.users;

/**
 * What a listing shows of an author.
 * @param displayName full name, or a placeholder when it cannot be shown
 * @param avatarUrl presigned avatar URL valid for one hour, or null
 */
public record AuthorSummary(String displayName, String avatarUrl) {

    /**
     * An author shown by name only, without an avatar.
     * @param displayName full name or placeholder
     * @return the summary with a null avatar
     */
    public static AuthorSummary named(final String displayName) {
        return new AuthorSummary(displayName, null);
    }
}
