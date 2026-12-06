package ar.edu.utn.frc.tup.p4.shared.error;

/** Invalid organization on an inbound event. */
public class MissingEventOrganizationException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** @param message failure details */
    public MissingEventOrganizationException(String message) {
        super(message);
    }

    /** @param message failure details
     * @param cause parsing failure
     */
    public MissingEventOrganizationException(String message, Throwable cause) {
        super(message, cause);
    }
}
