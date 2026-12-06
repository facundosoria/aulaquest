package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentRecord;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.ConsentRequiredException;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogConsentValidatorTest {

    private static final Instant NOW = Instant.parse("2026-10-03T12:00:00Z");

    private final ConsentProperties properties = new ConsentProperties("1", "es", Set.of("99"),
            Duration.ofMinutes(2));

    private final ConsentCatalog catalog = new ConsentCatalog(properties, new DefaultResourceLoader());

    private final CatalogConsentValidator validator = new CatalogConsentValidator(catalog, properties,
            new MutableClock(NOW));

    private ConsentRecord current(Instant acceptedAt) {
        return new ConsentRecord("1", acceptedAt, catalog.current().textHash());
    }

    private void assertRefused(ConsentRecord consent, String detailPart) {
        assertThatThrownBy(() -> validator.validate(consent)).isInstanceOf(ConsentRequiredException.class)
                .hasMessageContaining(detailPart);
    }

    @Test
    void acceptsTheCurrentTextWithItsHash() {
        assertThatCode(() -> validator.validate(current(NOW.minusSeconds(30)))).doesNotThrowAnyException();
    }

    @Test
    void acceptsAnOlderVersionThatIsStillAcceptedWithItsOwnHash() {
        ConsentRecord older = new ConsentRecord("99", NOW, catalog.find("99").orElseThrow().textHash());

        assertThatCode(() -> validator.validate(older)).doesNotThrowAnyException();
    }

    @Test
    void theHashMayBeSentInUpperCaseOrWithSpaces() {
        String hash = catalog.current().textHash();

        assertThatCode(() -> validator.validate(new ConsentRecord("1", NOW, " " + hash.toUpperCase() + " ")))
                .doesNotThrowAnyException();
    }

    @Test
    void aMissingConsentIsRefused() {
        assertRefused(null, "tenés que aceptar");
    }

    @Test
    void anUnknownOrBlankVersionIsRefused() {
        assertRefused(new ConsentRecord("7", NOW, catalog.current().textHash()), "ya no está vigente");
        assertRefused(new ConsentRecord(" ", NOW, catalog.current().textHash()), "ya no está vigente");
        assertRefused(new ConsentRecord(null, NOW, catalog.current().textHash()), "ya no está vigente");
    }

    @Test
    void aRetiredVersionIsRefusedEvenWithItsOwnHash() {
        ConsentProperties onlyTwo = new ConsentProperties("2", "es", Set.of(), Duration.ofMinutes(2));
        ConsentCatalog released = new ConsentCatalog(onlyTwo, new DefaultResourceLoader());
        CatalogConsentValidator strict = new CatalogConsentValidator(released, onlyTwo, new MutableClock(NOW));
        String versionOneHash = catalog.find("1").orElseThrow().textHash();

        assertThatThrownBy(() -> strict.validate(new ConsentRecord("1", NOW, versionOneHash)))
                .isInstanceOf(ConsentRequiredException.class).hasMessageContaining("ya no está vigente");
        assertThatCode(() -> strict.validate(new ConsentRecord("2", NOW, released.current().textHash())))
                .doesNotThrowAnyException();
    }

    @Test
    void theHashOfAnotherVersionDoesNotMatch() {
        assertRefused(new ConsentRecord("1", NOW, catalog.find("99").orElseThrow().textHash()), "no coincide");
        assertRefused(new ConsentRecord("1", NOW, "abc"), "no coincide");
        assertRefused(new ConsentRecord("1", NOW, null), "no coincide");
    }

    @Test
    void anAcceptanceWithoutTimeIsRefused() {
        assertRefused(current(null), "Falta la fecha");
    }

    @Test
    void theAcceptanceTimeMayBeAheadOnlyByTheSkew() {
        assertThatCode(() -> validator.validate(current(NOW.plus(Duration.ofMinutes(2))))).doesNotThrowAnyException();
        assertRefused(current(NOW.plus(Duration.ofMinutes(2)).plusMillis(1)), "posterior a la hora actual");
    }

    @Test
    void theMessagesAreInSpanishAndNeverEchoWhatWasSent() {
        assertThatThrownBy(() -> validator.validate(new ConsentRecord("secret-version", NOW, "secret-hash")))
                .hasMessageNotContaining("secret-version").hasMessageNotContaining("secret-hash");
        assertThatThrownBy(() -> validator.validate(new ConsentRecord("1", NOW, "secret-hash")))
                .hasMessageNotContaining("secret-hash");
    }

    @Test
    void everyRefusalCarriesItsMachineReadableReason() {
        assertReason(null, ConsentRequiredException.Reason.MISSING);
        assertReason(new ConsentRecord("7", NOW, catalog.current().textHash()),
                ConsentRequiredException.Reason.VERSION_INVALID);
        assertReason(new ConsentRecord("1", NOW, "abc"), ConsentRequiredException.Reason.TEXT_MISMATCH);
        assertReason(current(null), ConsentRequiredException.Reason.DATE_MISSING);
        assertReason(current(NOW.plus(Duration.ofMinutes(2)).plusMillis(1)),
                ConsentRequiredException.Reason.DATE_IN_FUTURE);
    }

    private void assertReason(ConsentRecord consent, ConsentRequiredException.Reason reason) {
        assertThatThrownBy(() -> validator.validate(consent)).isInstanceOfSatisfying(ConsentRequiredException.class,
                refusal -> org.assertj.core.api.Assertions.assertThat(refusal.getReason()).isEqualTo(reason));
    }
}
