package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link OfferPublicationTimeline}: the pure time arithmetic
 * that decides when an offer publication expires.
 */
class OfferPublicationTimelineTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 16, 10, 0);

    private static CourseCatalogOfferEntity offer() {
        return new CourseCatalogOfferEntity();
    }

    @Test
    @DisplayName("start activates the offer and expires at its own deadline when earlier than the cutoff")
    void startUsesOwnDeadlineWhenEarlier() {
        CourseCatalogOfferEntity offer = offer();
        offer.setPublicationRemainingSeconds(600L);
        offer.setPublicationCohortCutoffAt(NOW.plusDays(1));

        OfferPublicationTimeline.start(offer, NOW);

        assertThat(offer.getActive()).isTrue();
        assertThat(offer.getPublicationActivatedAt()).isEqualTo(NOW);
        assertThat(offer.getPublicationExpiresAt()).isEqualTo(NOW.plusSeconds(600));
    }

    @Test
    @DisplayName("start is capped by the cohort cutoff when the balance would outlive it")
    void startIsCappedByCutoff() {
        CourseCatalogOfferEntity offer = offer();
        offer.setPublicationRemainingSeconds(86_400L * 5);
        offer.setPublicationCohortCutoffAt(NOW.plusHours(1));

        OfferPublicationTimeline.start(offer, NOW);

        assertThat(offer.getPublicationExpiresAt()).isEqualTo(NOW.plusHours(1));
    }

    @Test
    @DisplayName("start without own duration expires at the cutoff, or never when there is none")
    void startWithoutBalance() {
        CourseCatalogOfferEntity withCutoff = offer();
        withCutoff.setPublicationCohortCutoffAt(NOW.plusDays(2));
        CourseCatalogOfferEntity unlimited = offer();

        OfferPublicationTimeline.start(withCutoff, NOW);
        OfferPublicationTimeline.start(unlimited, NOW);

        assertThat(withCutoff.getPublicationExpiresAt()).isEqualTo(NOW.plusDays(2));
        assertThat(unlimited.getPublicationExpiresAt()).isNull();
        assertThat(unlimited.getActive()).isTrue();
    }

    @Test
    @DisplayName("stop deactivates and clears the running clock but keeps the frozen balance")
    void stopClearsClockOnly() {
        CourseCatalogOfferEntity offer = offer();
        offer.setActive(Boolean.TRUE);
        offer.setPublicationActivatedAt(NOW);
        offer.setPublicationExpiresAt(NOW.plusHours(1));
        offer.setPublicationRemainingSeconds(3_600L);

        OfferPublicationTimeline.stop(offer);

        assertThat(offer.getActive()).isFalse();
        assertThat(offer.getPublicationActivatedAt()).isNull();
        assertThat(offer.getPublicationExpiresAt()).isNull();
        assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(3_600L);
    }

    @Test
    @DisplayName("ownDeadline of an active offer is activation plus balance")
    void ownDeadlineActive() {
        CourseCatalogOfferEntity offer = offer();
        offer.setActive(Boolean.TRUE);
        offer.setPublicationActivatedAt(NOW);
        offer.setPublicationRemainingSeconds(120L);

        assertThat(OfferPublicationTimeline.ownDeadline(offer)).isEqualTo(NOW.plusSeconds(120));
    }

    @Test
    @DisplayName("ownDeadline of an active offer without balance is null")
    void ownDeadlineActiveWithoutBalance() {
        CourseCatalogOfferEntity offer = offer();
        offer.setActive(Boolean.TRUE);
        offer.setPublicationActivatedAt(NOW);

        assertThat(OfferPublicationTimeline.ownDeadline(offer)).isNull();
    }

    @Test
    @DisplayName("ownDeadline of an active legacy row (no activation instant) is its fixed date")
    void ownDeadlineActiveLegacy() {
        CourseCatalogOfferEntity offer = offer();
        offer.setActive(Boolean.TRUE);
        offer.setPublicationExpiresAt(NOW.plusDays(3));

        assertThat(OfferPublicationTimeline.ownDeadline(offer)).isEqualTo(NOW.plusDays(3));
    }

    @Test
    @DisplayName("ownDeadline of a paused offer is null, except a legacy row that keeps its date")
    void ownDeadlinePaused() {
        CourseCatalogOfferEntity paused = offer();
        paused.setActive(Boolean.FALSE);
        paused.setPublicationRemainingSeconds(60L);
        paused.setPublicationExpiresAt(NOW.plusDays(1));
        CourseCatalogOfferEntity legacy = offer();
        legacy.setActive(Boolean.FALSE);
        legacy.setPublicationExpiresAt(NOW.plusDays(1));

        assertThat(OfferPublicationTimeline.ownDeadline(paused)).isNull();
        assertThat(OfferPublicationTimeline.ownDeadline(legacy)).isEqualTo(NOW.plusDays(1));
    }

    @Test
    @DisplayName("frozenBalance prefers the stored balance over the legacy date")
    void frozenBalancePrefersStored() {
        CourseCatalogOfferEntity offer = offer();
        offer.setPublicationRemainingSeconds(42L);
        offer.setPublicationExpiresAt(NOW.plusDays(1));

        assertThat(OfferPublicationTimeline.frozenBalance(offer, NOW)).isEqualTo(42L);
    }

    @Test
    @DisplayName("frozenBalance of a legacy row is its date minus now, negative when past")
    void frozenBalanceLegacy() {
        CourseCatalogOfferEntity future = offer();
        future.setPublicationExpiresAt(NOW.plusMinutes(5));
        CourseCatalogOfferEntity past = offer();
        past.setPublicationExpiresAt(NOW.minusMinutes(1));

        assertThat(OfferPublicationTimeline.frozenBalance(future, NOW)).isEqualTo(300L);
        assertThat(OfferPublicationTimeline.frozenBalance(past, NOW)).isEqualTo(-60L);
        assertThat(OfferPublicationTimeline.frozenBalance(offer(), NOW)).isNull();
    }

    @Test
    @DisplayName("isActive is true only for an explicit TRUE")
    void isActiveIsNullSafe() {
        CourseCatalogOfferEntity offer = offer();
        assertThat(OfferPublicationTimeline.isActive(offer)).isFalse();
        offer.setActive(Boolean.FALSE);
        assertThat(OfferPublicationTimeline.isActive(offer)).isFalse();
        offer.setActive(Boolean.TRUE);
        assertThat(OfferPublicationTimeline.isActive(offer)).isTrue();
    }

    @Test
    @DisplayName("earliest ignores nulls and picks the lower instant")
    void earliestHandlesNulls() {
        LocalDateTime later = NOW.plusHours(1);

        assertThat(OfferPublicationTimeline.earliest(null, null)).isNull();
        assertThat(OfferPublicationTimeline.earliest(NOW, null)).isEqualTo(NOW);
        assertThat(OfferPublicationTimeline.earliest(null, later)).isEqualTo(later);
        assertThat(OfferPublicationTimeline.earliest(NOW, later)).isEqualTo(NOW);
        assertThat(OfferPublicationTimeline.earliest(later, NOW)).isEqualTo(NOW);
    }

    @Test
    @DisplayName("secondsUntil and toSeconds convert optional values")
    void conversions() {
        assertThat(OfferPublicationTimeline.secondsUntil(null, NOW)).isNull();
        assertThat(OfferPublicationTimeline.secondsUntil(NOW.plusSeconds(90), NOW)).isEqualTo(90L);
        assertThat(OfferPublicationTimeline.toSeconds(null)).isNull();
        assertThat(OfferPublicationTimeline.toSeconds(3)).isEqualTo(180L);
    }
}
