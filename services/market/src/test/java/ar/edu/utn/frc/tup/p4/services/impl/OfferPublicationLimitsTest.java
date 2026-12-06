package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link OfferPublicationLimits}: duration and cohort-window
 * validations, including the error codes and params the frontend relies on.
 */
class OfferPublicationLimitsTest {

    private static CourseCatalogOfferEntity named(String name) {
        CourseCatalogOfferEntity offer = new CourseCatalogOfferEntity();
        offer.setCustomName(name);
        return offer;
    }

    @Test
    @DisplayName("requireTimeLeft accepts unlimited and exactly one minute")
    void requireTimeLeftAccepts() {
        assertThatCode(() -> OfferPublicationLimits.requireTimeLeft(null)).doesNotThrowAnyException();
        assertThatCode(() -> OfferPublicationLimits.requireTimeLeft(60L)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireTimeLeft rejects less than a minute on the active field with max 0")
    void requireTimeLeftRejects() {
        assertThatThrownBy(() -> OfferPublicationLimits.requireTimeLeft(59L))
                .isInstanceOfSatisfying(CatalogValidationException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo("active");
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                    assertThat(ex.getFieldParams()).containsEntry("min", 1).containsEntry("max", 0L);
                });
    }

    @Test
    @DisplayName("requireBalanceFits ignores missing values and accepts an equal balance")
    void requireBalanceFitsAccepts() {
        assertThatCode(() -> OfferPublicationLimits.requireBalanceFits(null, 10L, "f")).doesNotThrowAnyException();
        assertThatCode(() -> OfferPublicationLimits.requireBalanceFits(10L, null, "f")).doesNotThrowAnyException();
        assertThatCode(() -> OfferPublicationLimits.requireBalanceFits(600L, 600L, "f")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireBalanceFits rejects a longer balance reporting max in whole minutes (rounded down)")
    void requireBalanceFitsRejects() {
        assertThatThrownBy(() -> OfferPublicationLimits.requireBalanceFits(700L, 659L, "publication_duration_minutes"))
                .isInstanceOfSatisfying(CatalogValidationException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo("publication_duration_minutes");
                    assertThat(ex.getFieldParams()).containsEntry("max", 10L);
                });
    }

    @Test
    @DisplayName("requireActivationFits does nothing when the cohort has no cutoff")
    void activationUnlimited() {
        assertThatCode(() -> OfferPublicationLimits.requireActivationFits(named("A"), 999_999L, null))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireActivationFits accepts a balance equal to the time left")
    void activationBoundary() {
        assertThatCode(() -> OfferPublicationLimits.requireActivationFits(named("A"), 120L, 120L))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireActivationFits rejects under a minute left as 400 on the active field")
    void activationUnderOneMinute() {
        assertThatThrownBy(() -> OfferPublicationLimits.requireActivationFits(named("Pack"), null, 30L))
                .isInstanceOfSatisfying(OfferUpdateNotAllowedException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                    assertThat(ex.getField()).isEqualTo("active");
                    assertThat(ex.getMessage()).contains("Pack").contains("menos de un minuto");
                });
    }

    @Test
    @DisplayName("requireActivationFits rejects an oversized balance and formats days, hours and minutes")
    void activationBalanceTooLong() {
        long balance = (24L * 60 + 2 * 60 + 3) * 60;
        long left = 90L * 60 + 45;

        assertThatThrownBy(() -> OfferPublicationLimits.requireActivationFits(named("Pack"), balance, left))
                .isInstanceOfSatisfying(OfferUpdateNotAllowedException.class, ex -> {
                    assertThat(ex.getMessage()).contains("1 d 2 h 3 min").contains("0 d 1 h 30 min");
                    assertThat(ex.getParams()).containsEntry("max", 90L).containsEntry("min", 1);
                });
    }

    @Test
    @DisplayName("requireActivationFits rounds a partial balance minute up in the message")
    void activationRoundsBalanceUp() {
        assertThatThrownBy(() -> OfferPublicationLimits.requireActivationFits(named("P"), 61L, 60L))
                .hasMessageContaining("0 d 0 h 2 min");
    }

    @Test
    @DisplayName("normalizeDuration maps null and 0 to none and keeps positive values")
    void normalizeDuration() {
        assertThat(OfferPublicationLimits.normalizeDuration(null)).isNull();
        assertThat(OfferPublicationLimits.normalizeDuration(0)).isNull();
        assertThat(OfferPublicationLimits.normalizeDuration(15)).isEqualTo(15);
    }

    @Test
    @DisplayName("normalizeDuration rejects a negative duration with min 1")
    void normalizeDurationNegative() {
        assertThatThrownBy(() -> OfferPublicationLimits.normalizeDuration(-5))
                .isInstanceOfSatisfying(CatalogValidationException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo(OfferPublicationLimits.DURATION_FIELD);
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                    assertThat(ex.getFieldParams()).containsEntry("min", 1);
                });
    }
}
