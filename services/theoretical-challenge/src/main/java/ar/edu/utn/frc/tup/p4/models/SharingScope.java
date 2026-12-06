package ar.edu.utn.frc.tup.p4.models;

/**
 * HU112 - Who can see a question shared in the catalogue.
 *
 * <p>The values are the rows of the reference table {@code teoricos.sharing_scopes}: adding one here
 * requires the same {@code INSERT} in a new migration.</p>
 */
public enum SharingScope {

    /** Only professors of the author's organization see it. The default when sharing. */
    ORGANIZATION,

    /**
     * Every organization sees it. An explicit publication by the author: other organizations see the
     * question without its author, and a copy is born in the organization of whoever copies it.
     */
    PLATFORM
}
