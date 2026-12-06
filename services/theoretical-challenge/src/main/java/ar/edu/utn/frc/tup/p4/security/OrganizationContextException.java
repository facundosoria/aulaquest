package ar.edu.utn.frc.tup.p4.security;

import org.springframework.http.HttpStatus;

/** An organization-context rejection with the public RFC 9457 error type required by the platform. */
public final class OrganizationContextException extends RuntimeException {

    /** The absolute error type URI prefix shared by organization-context errors. */
    public static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    /** The slug used when a tenant route has no organization header. */
    public static final String REQUIRED = "organization-required";

    /** The slug used when a query assertion differs from the organization header. */
    public static final String MISMATCH = "organization-mismatch";

    private static final long serialVersionUID = 1L;

    /** The HTTP status of the rejection. */
    private final HttpStatus httpStatus;

    /** The absolute type URI of the rejection. */
    private final String typeUri;

    /**
     * Builds a public organization-context rejection.
     *
     * @param responseStatus the HTTP status
     * @param slug the stable error type slug
     * @param message the public message
     */
    public OrganizationContextException(final HttpStatus responseStatus, final String slug, final String message) {
        super(message);
        this.httpStatus = responseStatus;
        this.typeUri = TYPE_PREFIX + slug;
    }

    /** @return the HTTP status */
    public HttpStatus status() {
        return httpStatus;
    }

    /** @return the absolute RFC 9457 type URI */
    public String type() {
        return typeUri;
    }
}
