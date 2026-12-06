package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * Decides whether the consent sent with the exchange is acceptable (SES-004).
 */
@SuppressWarnings("PMD.CommentSize")
public interface ConsentValidatorPort {

    /**
     * Checks a consent.
     * @param consent the consent sent with the exchange, null when it was missing
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.ConsentRequiredException when the
     *         consent is missing or not acceptable
     */
    void validate(ConsentRecord consent);
}
