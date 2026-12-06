package ar.edu.utn.frc.tup.p4.common.events;

/** Event types of the platform that more than one consumer has to recognize. */
public final class PlatformEventTypes {

    /**
     * A microservice declares the parameters it can read. It travels in the
     * topic of the microservice's own domain (contratos-kafka v11: one topic
     * per domain), so every ingestion consumer of such a topic must skip it
     * before reading the key.
     */
    public static final String PARAMETER_CATALOG_DECLARED = "PARAMETER_CATALOG_DECLARED";

    /** Constants only: it must not be instantiated. */
    private PlatformEventTypes() {
    }
}
