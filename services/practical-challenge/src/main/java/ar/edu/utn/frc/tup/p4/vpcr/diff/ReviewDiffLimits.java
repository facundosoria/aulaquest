package ar.edu.utn.frc.tup.p4.vpcr.diff;

/** Contract limits shared by diff generation and authoring validation. */
public final class ReviewDiffLimits {
    /** Maximum number of files in one review. */
    public static final int MAX_FILES = 10;
    /** Maximum number of normalized lines per file. */
    public static final int MAX_LINES = 1_000;
    /** Maximum UTF-8 bytes per file. */
    public static final int MAX_BYTES = 128 * 1024;

    private ReviewDiffLimits() {
        // Constants only.
    }
}
