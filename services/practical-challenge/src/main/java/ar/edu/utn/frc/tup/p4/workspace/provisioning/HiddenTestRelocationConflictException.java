package ar.edu.utn.frc.tup.p4.workspace.provisioning;

/**
 * A classic hidden test cannot move under the backend component,
 * because the component holds a blank file at that path.
 * It is not a configuration error: it has its own error code.
 */
public class HiddenTestRelocationConflictException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /** The component path that already holds other content. */
    private final String componentPath;

    /**
     * Creates the exception.
     * @param path the component path that already holds other content
     */
    public HiddenTestRelocationConflictException(String path) {
        super("The hidden test " + path + " exists under the backend component but is blank, so the classic copy"
                + " of the tests branch cannot be dropped in its favour");
        this.componentPath = path;
    }

    /**
     * Names the conflicting path.
     * @return the component path that already holds other content
     */
    public String getComponentPath() {
        return componentPath;
    }
}
