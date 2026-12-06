package ar.edu.utn.frc.tup.p4.services.material;

/**
 * Publication status of a section activity or material as exposed to service
 * consumers. Only {@link #PUBLISHED} material is meant to be linked by a
 * consumer; {@link #DRAFT} exists but is not published yet, and
 * {@link #NOT_AVAILABLE} was given de baja and must not expose its resource.
 */
public enum MaterialPublicationStatus {

    /** Visible to consumers and linkable. */
    PUBLISHED,

    /** Exists but is not published yet, so it cannot be linked. */
    DRAFT,

    /** Unpublished or given de baja; the resource must not be exposed. */
    NOT_AVAILABLE
}
