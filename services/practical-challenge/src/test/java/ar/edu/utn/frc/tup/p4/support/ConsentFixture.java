package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;

import java.time.Instant;

/**
 * The consent JSON an app sends with the exchange, built from the real catalog so it
 * carries the real version and hash.
 */
public final class ConsentFixture {

    private ConsentFixture() {
    }

    /**
     * Builds a valid consent of the current text.
     * @param catalog the released texts
     * @param acceptedAt when the student accepted
     * @return the consent object as JSON
     */
    public static String json(ConsentCatalog catalog, Instant acceptedAt) {
        return json(catalog.current().version(), acceptedAt, catalog.current().textHash());
    }

    /**
     * Builds a consent with any version and hash, valid or not.
     * @param version the version reported by the app
     * @param acceptedAt when the student accepted
     * @param textHash the hash reported by the app
     * @return the consent object as JSON
     */
    public static String json(String version, Instant acceptedAt, String textHash) {
        return "{\"version\":\"" + version + "\",\"accepted_at\":\"" + acceptedAt + "\",\"text_hash\":\"" + textHash
                + "\"}";
    }
}
