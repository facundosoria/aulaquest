package ar.edu.utn.frc.tup.p4.security;

/** A service request has invalid organization context. */
public final class OrganizationScopeException extends RuntimeException {

    /** Serialization version for the rejection carrier. */
    private static final long serialVersionUID = 1L;

    /** The stable RFC 9457 problem type suffix. */
    public enum Type {
        /** Header and query carry different organizations. */
        MISMATCH("organization-mismatch", "Organization header does not match organization_id"),
        /** The trusted header is missing from a tenant request. */
        REQUIRED("organization-required", "Organization header is required");

        /** Stable problem type suffix. */
        private final String typeSlug;
        /** Human-readable rejection reason. */
        private final String reason;

        Type(String slugValue, String messageValue) {
            typeSlug = slugValue;
            reason = messageValue;
        }

        /**
         * Returns the stable RFC 9457 type suffix.
         *
         * @return type suffix
         */
        public String slug() {
            return typeSlug;
        }

        /**
         * Returns the human-readable reason for this rejection.
         *
         * @return reason text
         */
        public String message() {
            return reason;
        }
    }

    /** Rejection kind carried to the HTTP layer. */
    private final Type rejectionType;

    private OrganizationScopeException(Type errorType) {
        super(errorType.message());
        rejectionType = errorType;
    }

    /** Creates the rejection for a missing service organization header.
     *
     * @return the missing-organization rejection
     */
    public static OrganizationScopeException required() {
        return new OrganizationScopeException(Type.REQUIRED);
    }

    /** Creates the rejection for a query that conflicts with the service header.
     *
     * @return the mismatched-organization rejection
     */
    public static OrganizationScopeException mismatch() {
        return new OrganizationScopeException(Type.MISMATCH);
    }

    /**
     * Returns the stable error kind.
     *
     * @return organization mismatch or missing-header type
     */
    public Type type() {
        return rejectionType;
    }
}
