package ar.edu.utn.frc.tup.p4.services.content;

/**
 * One file of a saved repository, as the page shows it.
 * @param path path from the root of the repository
 * @param size size in bytes, or {@code null} when unknown
 * @param content UTF-8 text, or {@code null} when it is shown only on GitHub
 * @param reason why there is no content, or {@code null}
 * @param htmlUrl the file at the pinned commit on GitHub
 */
public record RepositoryFileView(String path, Long size, String content, Reason reason, String htmlUrl) {

    /** Why a file is shown only on GitHub. */
    public enum Reason {

        /** Larger than the configured limit. */
        TOO_LARGE,

        /** Not UTF-8 text: an image, a binary, another encoding. */
        BINARY
    }

    /**
     * @return true when the content is shown in the page
     */
    public boolean previewable() {
        return content != null;
    }
}
