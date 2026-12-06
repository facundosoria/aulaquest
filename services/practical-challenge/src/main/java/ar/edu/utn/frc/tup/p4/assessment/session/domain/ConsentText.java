package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * A released version of the consent text.
 *
 * @param version the version, which never changes once released
 * @param locale the language of the text
 * @param text the normalized text
 * @param textHash lowercase hex SHA-256 of the normalized text
 */
public record ConsentText(String version, String locale, String text, String textHash) {
}
