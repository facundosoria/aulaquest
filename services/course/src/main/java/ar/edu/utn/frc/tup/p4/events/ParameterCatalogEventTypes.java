package ar.edu.utn.frc.tup.p4.events;

/** Event contract identifiers for the parameter catalog topic. */
public final class ParameterCatalogEventTypes {

    /** Complete declaration of the parameters a microservice can consume. */
    public static final String PARAMETER_CATALOG_DECLARED = "PARAMETER_CATALOG_DECLARED";

    /** Current version of the catalog-declaration event contract. */
    public static final int PARAMETER_CATALOG_DECLARED_VERSION = 1;

    private ParameterCatalogEventTypes() {
    }
}
