package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentRecord;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentText;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentValidatorPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.ConsentRequiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.ConsentRequiredException.Reason;

import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Accepts only an explicit consent of an identified text (SES-004): the version is
 * known, the hash is the one of that version and the acceptance time is not in the
 * future. The messages are for the student and never echo what was sent.
 */
@Component
public final class CatalogConsentValidator implements ConsentValidatorPort {

    /** The released texts. */
    private final ConsentCatalog catalog;

    /** Consent settings. */
    private final ConsentProperties properties;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the validator.
     * @param consentCatalog the released texts
     * @param consentProperties consent settings
     * @param timeSource time source
     */
    public CatalogConsentValidator(ConsentCatalog consentCatalog, ConsentProperties consentProperties,
            Clock timeSource) {
        this.catalog = consentCatalog;
        this.properties = consentProperties;
        this.clock = timeSource;
    }

    @Override
    public void validate(ConsentRecord consent) {
        if (consent == null) {
            throw new ConsentRequiredException(Reason.MISSING, "Para empezar tenés que aceptar el consentimiento.");
        }
        ConsentText text = catalog.find(consent.version()).orElseThrow(() -> new ConsentRequiredException(Reason.VERSION_INVALID,
                "La versión del consentimiento que aceptaste ya no está vigente. "
                        + "Volvé a leer el texto actual y aceptalo."));
        if (consent.textHash() == null || !text.textHash().equalsIgnoreCase(consent.textHash().trim())) {
            throw new ConsentRequiredException(Reason.TEXT_MISMATCH, "El texto que aceptaste no coincide con el de esa versión. "
                    + "Volvé a leer el texto actual y aceptalo.");
        }
        if (consent.acceptedAt() == null) {
            throw new ConsentRequiredException(Reason.DATE_MISSING, "Falta la fecha en la que aceptaste el consentimiento.");
        }
        if (consent.acceptedAt().isAfter(clock.instant().plus(properties.maxFutureSkew()))) {
            throw new ConsentRequiredException(Reason.DATE_IN_FUTURE, "La fecha de aceptación es posterior a la hora actual. "
                    + "Revisá la fecha y la hora de tu computadora.");
        }
    }
}
