package ar.edu.utn.frc.tup.p4.shared.error;

/**
 * A person reached an organization route without {@code X-Organization-Id}.
 * It answers the generic route-not-found 404, never a default organization.
 */
public class OrganizationContextMissingException extends RuntimeException {

    /** Serialization id. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception. */
    public OrganizationContextMissingException() {
        super("The request has no organization context");
    }
}
