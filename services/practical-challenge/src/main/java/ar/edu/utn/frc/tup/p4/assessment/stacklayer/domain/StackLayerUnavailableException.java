package ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain;

/**
 * The session stack names a toolchain whose layer is not published for the requested architecture.
 * It is a server-side gap, not a missing route: answering 404 would make the desktop fall back to a
 * single Maven layer, which is wrong for a Node challenge.
 */
@SuppressWarnings("PMD.CommentSize")
public class StackLayerUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Toolchain alias without a published layer. */
    private final String toolchain;

    /** Architecture that was requested. */
    private final String architecture;

    /**
     * Creates the exception.
     * @param missingToolchain toolchain alias without a published layer
     * @param requestedArch architecture that was requested
     */
    public StackLayerUnavailableException(String missingToolchain, String requestedArch) {
        super("No stack layer is published for toolchain " + missingToolchain + " on " + requestedArch);
        this.toolchain = missingToolchain;
        this.architecture = requestedArch;
    }

    /**
     * Returns the toolchain alias without a published layer.
     * @return the toolchain alias
     */
    public String family() {
        return toolchain;
    }

    /**
     * Returns the architecture that was requested.
     * @return the architecture
     */
    public String arch() {
        return architecture;
    }
}
