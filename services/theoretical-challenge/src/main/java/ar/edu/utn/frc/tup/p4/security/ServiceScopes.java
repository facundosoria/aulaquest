package ar.edu.utn.frc.tup.p4.security;

/** Scopes already granted to service callers of this API. */
public final class ServiceScopes {

    /** Existing Engine-to-Theoretical correction dispatch and recovery contract. */
    public static final String CORRECTION_REQUEST = "theoretical-challenge.correction.request";

    private ServiceScopes() {
    }
}
