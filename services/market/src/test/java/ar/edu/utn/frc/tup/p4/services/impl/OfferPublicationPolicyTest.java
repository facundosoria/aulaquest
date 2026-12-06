package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link OfferPublicationPolicy}: publication duration, pause
 * balance, restart, final expiry, cohort cutoff and legacy rows (Task #9331).
 */
class OfferPublicationPolicyTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 16, 10, 0);

    private static final LocalDateTime CUTOFF = NOW.plusDays(10);

    private static final String DURATION_FIELD = "publication_duration_minutes";

    private static final String ACTIVE_FIELD = "active";

    private static final String RESTART_FIELD = "restart_publication";

    private static final String OFFER_NAME = "Poción de vida";

    private static OfferPublicationPolicy at(LocalDateTime instant) {
        return new OfferPublicationPolicy(Clock.fixed(instant.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }

    private static CourseCatalogOfferEntity created(boolean active, Integer minutes, LocalDateTime cutoff) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(9L).customName(OFFER_NAME).build();
        at(NOW).create(offer, active, minutes, cutoff);
        return offer;
    }

    private static void assertRejectedAsExpired(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(OfferUpdateNotAllowedException.class)
                .extracting("code")
                .isEqualTo(MarketErrorCode.MARKET_OFFER_EXPIRED_NOT_REACTIVABLE);
    }

    private static void assertUpdateNotAllowedOn(Runnable action, String field, MarketErrorCode code) {
        assertThatThrownBy(action::run)
                .isInstanceOf(OfferUpdateNotAllowedException.class)
                .satisfies(ex -> {
                    OfferUpdateNotAllowedException rejection = (OfferUpdateNotAllowedException) ex;
                    assertThat(rejection.getField()).isEqualTo(field);
                    assertThat(rejection.getCode()).isEqualTo(code);
                    assertThat(rejection.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    private static void assertValidationOn(Runnable action, String field) {
        assertThatThrownBy(action::run)
                .isInstanceOf(CatalogValidationException.class)
                .satisfies(ex -> {
                    CatalogValidationException validation = (CatalogValidationException) ex;
                    assertThat(validation.getField()).isEqualTo(field);
                    assertThat(validation.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                });
    }

    @Nested
    @DisplayName("create")
    class Create {

        @Test
        @DisplayName("an inactive offer stores its full balance and consumes nothing until activation")
        void create_should_consumeNothing_when_inactive() {
            CourseCatalogOfferEntity offer = created(false, 60, CUTOFF);

            assertThat(offer.getActive()).isFalse();
            assertThat(offer.getPublicationDurationMinutes()).isEqualTo(60);
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(3600L);
            assertThat(offer.getPublicationActivatedAt()).isNull();
            assertThat(offer.getPublicationExpiresAt()).isNull();
            assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(CUTOFF);

            LocalDateTime later = NOW.plusDays(2);
            at(later).activate(offer, CUTOFF);

            assertThat(offer.getActive()).isTrue();
            assertThat(offer.getPublicationActivatedAt()).isEqualTo(later);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(later.plusMinutes(60));
        }

        @Test
        @DisplayName("an active offer starts its clock on creation")
        void create_should_startClock_when_active() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);

            assertThat(offer.getActive()).isTrue();
            assertThat(offer.getPublicationActivatedAt()).isEqualTo(NOW);
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(3600L);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(NOW.plusMinutes(60));
            assertThat(offer.getPublicationExpiredAt()).isNull();
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(ints = 0)
        @DisplayName("null or 0 minutes means no own duration: published until the cohort cutoff")
        void create_should_runUntilCutoff_when_noOwnDuration(Integer minutes) {
            CourseCatalogOfferEntity offer = created(true, minutes, CUTOFF);

            assertThat(offer.getPublicationDurationMinutes()).isNull();
            assertThat(offer.getPublicationRemainingSeconds()).isNull();
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(CUTOFF);
        }

        @Test
        @DisplayName("a negative duration is rejected")
        void create_should_reject_when_durationNegative() {
            CourseCatalogOfferEntity offer = new CourseCatalogOfferEntity();

            assertValidationOn(() -> at(NOW).create(offer, true, -1, CUTOFF), DURATION_FIELD);
        }

        @Test
        @DisplayName("the maximum duration is exactly the time left until the cutoff")
        void create_should_acceptUpToTimeLeft_when_cutoffClose() {
            LocalDateTime cutoff = NOW.plusMinutes(90);

            assertThatCode(() -> created(true, 90, cutoff)).doesNotThrowAnyException();
            assertValidationOn(() -> created(true, 91, cutoff), DURATION_FIELD);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        @DisplayName("with less than one minute left nothing can be published")
        void create_should_reject_when_lessThanOneMinuteLeft(boolean active) {
            assertValidationOn(() -> created(active, null, NOW.plusSeconds(59)), ACTIVE_FIELD);
            assertThatCode(() -> created(active, null, NOW.plusSeconds(60))).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("pause and reactivation")
    class PauseAndReactivation {

        @Test
        @DisplayName("pause freezes the balance, time passing while paused consumes nothing")
        void pause_should_freezeBalance_when_timePassesWhilePaused() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);

            at(NOW.plusMinutes(20)).pause(offer, CUTOFF);

            assertThat(offer.getActive()).isFalse();
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(2400L);
            assertThat(offer.getPublicationActivatedAt()).isNull();
            assertThat(offer.getPublicationExpiresAt()).isNull();

            LocalDateTime reactivation = NOW.plusDays(3);
            assertThat(at(reactivation).evaluateExpiry(offer, CUTOFF)).isFalse();
            at(reactivation).activate(offer, CUTOFF);

            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(2400L);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(reactivation.plusMinutes(40));
        }

        @Test
        @DisplayName("activation does not re-snapshot the stored cohort cutoff")
        void activate_should_keepStoredCutoff_when_cohortExtended() {
            LocalDateTime stored = NOW.plusHours(1);
            CourseCatalogOfferEntity offer = created(false, null, stored);

            at(NOW).activate(offer, NOW.plusHours(5));

            assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(stored);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(stored);
        }

        @Test
        @DisplayName("D16: a balance larger than the time left until the cutoff is rejected, not trimmed")
        void activate_should_reject_when_balanceExceedsTimeLeft() {
            LocalDateTime cutoff = NOW.plusHours(10);
            CourseCatalogOfferEntity offer = created(true, 120, cutoff);
            at(NOW.plusMinutes(10)).pause(offer, cutoff);

            assertUpdateNotAllowedOn(() -> at(NOW.plusHours(9)).activate(offer, cutoff), ACTIVE_FIELD,
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE);
            assertThat(offer.getActive()).isFalse();
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(6600L);

            at(cutoff.minusMinutes(110)).activate(offer, cutoff);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(cutoff);
        }

        @Test
        @DisplayName("D16 uses the earlier of the stored and the current cutoff")
        void activate_should_reject_when_currentCutoffMovedEarlier() {
            CourseCatalogOfferEntity offer = created(false, 120, CUTOFF);

            assertUpdateNotAllowedOn(() -> at(NOW).activate(offer, NOW.plusMinutes(119)), ACTIVE_FIELD,
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }

        @Test
        @DisplayName("D16 rejection detail is the approved Spanish copy with the offer name")
        void activate_should_explainInSpanish_when_balanceExceedsTimeLeft() {
            LocalDateTime cutoff = NOW.plusDays(2).plusHours(3);
            CourseCatalogOfferEntity offer = created(false, 60, cutoff);
            offer.setPublicationRemainingSeconds((3 * 24 * 60 + 5) * 60L - 30);

            assertThatThrownBy(() -> at(NOW.plusMinutes(1).plusSeconds(20)).activate(offer, cutoff))
                    .isInstanceOf(OfferUpdateNotAllowedException.class)
                    .hasMessage("No se puede activar «" + OFFER_NAME + "»: su duración (3 d 0 h 5 min) supera el "
                            + "tiempo restante de la cohorte (2 d 2 h 58 min). Edite la oferta y ajuste la duración.");
        }

        @Test
        @DisplayName("an offer without own duration cannot be activated with less than one minute left")
        void activate_should_reject_when_lessThanOneMinuteLeft() {
            CourseCatalogOfferEntity offer = created(false, null, CUTOFF);

            assertUpdateNotAllowedOn(() -> at(CUTOFF.minusSeconds(59)).activate(offer, CUTOFF), ACTIVE_FIELD,
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
    }

    @Nested
    @DisplayName("restart and duration change")
    class Restart {

        @Test
        @DisplayName("restart on an active offer restores the full duration from now")
        void restart_should_restoreFullDuration_when_active() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);
            LocalDateTime edit = NOW.plusMinutes(50);

            at(edit).restart(offer, CUTOFF);

            assertThat(offer.getPublicationActivatedAt()).isEqualTo(edit);
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(3600L);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(edit.plusMinutes(60));
        }

        @Test
        @DisplayName("restart on an inactive offer restores the balance and keeps it paused")
        void restart_should_restoreBalance_when_inactive() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);
            at(NOW.plusMinutes(50)).pause(offer, CUTOFF);

            at(NOW.plusMinutes(70)).restart(offer, CUTOFF);

            assertThat(offer.getActive()).isFalse();
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(3600L);
            assertThat(offer.getPublicationExpiresAt()).isNull();
        }

        @Test
        @DisplayName("decision 18: an offer running until cohort end cannot be restarted")
        void restart_should_reject_when_noOwnDuration() {
            CourseCatalogOfferEntity offer = created(true, null, CUTOFF);

            assertUpdateNotAllowedOn(() -> at(NOW.plusMinutes(5)).restart(offer, CUTOFF), RESTART_FIELD,
                    MarketErrorCode.VALIDATION_INVALID_VALUE);
            assertThat(offer.getPublicationActivatedAt()).isEqualTo(NOW);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(CUTOFF);
        }

        @Test
        @DisplayName("decision 18 rejection detail is Spanish in the formal register")
        void restart_should_explainInSpanish_when_noOwnDuration() {
            CourseCatalogOfferEntity offer = created(true, null, CUTOFF);

            assertThatThrownBy(() -> at(NOW.plusMinutes(5)).restart(offer, CUTOFF))
                    .isInstanceOf(OfferUpdateNotAllowedException.class)
                    .hasMessage("No se puede reiniciar «" + OFFER_NAME + "»: no tiene una duración propia "
                            + "configurada. Defina una duración para reiniciar su publicación.");
        }

        @Test
        @DisplayName("without restart an edit keeps the running balance")
        void snapshotOnEdit_should_keepBalance_when_noRestart() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);

            at(NOW.plusMinutes(50)).snapshotOnEdit(offer, CUTOFF);

            assertThat(offer.getPublicationExpiresAt()).isEqualTo(NOW.plusMinutes(60));
        }

        @Test
        @DisplayName("changing the duration always restarts: active runs from now")
        void changeDuration_should_restartFromNow_when_active() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);
            LocalDateTime edit = NOW.plusMinutes(10);

            at(edit).changeDuration(offer, 30, CUTOFF);

            assertThat(offer.getPublicationDurationMinutes()).isEqualTo(30);
            assertThat(offer.getPublicationActivatedAt()).isEqualTo(edit);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(edit.plusMinutes(30));
        }

        @Test
        @DisplayName("changing the duration on an inactive offer runs only from a later activation")
        void changeDuration_should_waitForActivation_when_inactive() {
            CourseCatalogOfferEntity offer = created(false, 60, CUTOFF);

            at(NOW.plusMinutes(10)).changeDuration(offer, 30, CUTOFF);

            assertThat(offer.getActive()).isFalse();
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(1800L);
            assertThat(offer.getPublicationExpiresAt()).isNull();
        }

        @Test
        @DisplayName("a new duration longer than the time left until the cutoff is rejected")
        void changeDuration_should_reject_when_longerThanTimeLeft() {
            CourseCatalogOfferEntity offer = created(true, 60, NOW.plusHours(2));

            assertValidationOn(() -> at(NOW.plusMinutes(10)).changeDuration(offer, 111, NOW.plusHours(2)),
                    DURATION_FIELD);
            assertThat(offer.getPublicationDurationMinutes()).isEqualTo(60);
        }
    }

    @Nested
    @DisplayName("final expiry")
    class FinalExpiry {

        @Test
        @DisplayName("the own deadline is the exact expiry boundary")
        void evaluateExpiry_should_markFinal_when_deadlineReached() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);

            assertThat(at(NOW.plusMinutes(60).minusSeconds(1)).evaluateExpiry(offer, CUTOFF)).isFalse();
            assertThat(offer.getPublicationExpiredAt()).isNull();

            assertThat(at(NOW.plusMinutes(60)).evaluateExpiry(offer, CUTOFF)).isTrue();
            assertThat(offer.getPublicationExpiredAt()).isEqualTo(NOW.plusMinutes(60));
        }

        static Stream<Arguments> revivingActions() {
            return Stream.of(
                    Arguments.of("restart", (BiConsumer<OfferPublicationPolicy, CourseCatalogOfferEntity>)
                            (policy, offer) -> policy.restart(offer, CUTOFF)),
                    Arguments.of("duration change", (BiConsumer<OfferPublicationPolicy, CourseCatalogOfferEntity>)
                            (policy, offer) -> policy.changeDuration(offer, 120, CUTOFF)),
                    Arguments.of("activation", (BiConsumer<OfferPublicationPolicy, CourseCatalogOfferEntity>)
                            (policy, offer) -> policy.activate(offer, CUTOFF)));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("revivingActions")
        @DisplayName("an expired offer never revives")
        void expiredOffer_should_neverRevive(String name,
                                             BiConsumer<OfferPublicationPolicy, CourseCatalogOfferEntity> action) {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);
            at(NOW.plusMinutes(30)).pause(offer, CUTOFF);
            offer.setPublicationExpiredAt(NOW.plusMinutes(45));
            OfferPublicationPolicy later = at(NOW.plusMinutes(90));

            assertRejectedAsExpired(() -> action.accept(later, offer));
            assertThat(offer.getActive()).isFalse();
            assertThat(offer.getPublicationExpiredAt()).isEqualTo(NOW.plusMinutes(45));
        }

        @Test
        @DisplayName("activation evaluates the deadline itself before reviving an elapsed offer")
        void activate_should_reject_when_deadlineElapsedButNotMarked() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);

            assertRejectedAsExpired(() -> at(NOW.plusMinutes(61)).activate(offer, CUTOFF));
            assertThat(offer.getPublicationExpiredAt()).isEqualTo(NOW.plusMinutes(60));
        }

        @Test
        @DisplayName("an edit save on an expired offer does not revive it nor re-snapshot")
        void snapshotOnEdit_should_notRevive_when_expired() {
            CourseCatalogOfferEntity offer = created(true, 60, CUTOFF);

            at(NOW.plusHours(2)).snapshotOnEdit(offer, CUTOFF.plusDays(1));

            assertThat(offer.getPublicationExpiredAt()).isEqualTo(NOW.plusMinutes(60));
            assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(CUTOFF);
        }
    }

    @Nested
    @DisplayName("cohort cutoff")
    class CohortCutoff {

        @Test
        @DisplayName("a cutoff moved earlier by Cursos wins immediately")
        void effectiveDeadline_should_useCurrentCutoff_when_movedEarlier() {
            CourseCatalogOfferEntity offer = created(true, null, CUTOFF);
            LocalDateTime earlier = NOW.plusHours(1);

            assertThat(at(NOW).effectiveDeadline(offer, earlier)).isEqualTo(earlier);
            assertThat(at(earlier).evaluateExpiry(offer, earlier)).isTrue();
            assertThat(offer.getPublicationExpiredAt()).isEqualTo(earlier);
        }

        @Test
        @DisplayName("an extended cutoff keeps the stored one until the professor saves an edit")
        void effectiveDeadline_should_keepStoredCutoff_until_editSaved() {
            LocalDateTime stored = NOW.plusHours(1);
            LocalDateTime extended = NOW.plusHours(5);
            CourseCatalogOfferEntity offer = created(true, null, stored);

            assertThat(at(NOW).effectiveDeadline(offer, extended)).isEqualTo(stored);

            at(NOW.plusMinutes(30)).snapshotOnEdit(offer, extended);

            assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(extended);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(extended);
            assertThat(at(NOW).effectiveDeadline(offer, extended)).isEqualTo(extended);
        }

        @Test
        @DisplayName("the effective deadline is the earliest of own deadline and both cutoffs")
        void effectiveDeadline_should_beOwnDeadline_when_earliest() {
            CourseCatalogOfferEntity offer = created(true, 30, CUTOFF);

            assertThat(at(NOW).effectiveDeadline(offer, CUTOFF.plusDays(1))).isEqualTo(NOW.plusMinutes(30));
        }

        @Test
        @DisplayName("a paused offer expires at the cohort cutoff")
        void evaluateExpiry_should_expirePausedOffer_when_cutoffReached() {
            LocalDateTime cutoff = NOW.plusHours(20);
            CourseCatalogOfferEntity offer = created(true, 600, cutoff);
            at(NOW.plusHours(1)).pause(offer, cutoff);

            assertThat(at(cutoff.minusSeconds(1)).evaluateExpiry(offer, cutoff)).isFalse();
            assertThat(at(cutoff).evaluateExpiry(offer, cutoff)).isTrue();
            assertThat(offer.getPublicationExpiredAt()).isEqualTo(cutoff);
        }

        @Test
        @DisplayName("an offer without own duration expires at the cohort cutoff")
        void evaluateExpiry_should_expireUntilCohortEndOffer_when_cutoffReached() {
            CourseCatalogOfferEntity offer = created(true, null, CUTOFF);

            assertThat(at(CUTOFF).evaluateExpiry(offer, CUTOFF)).isTrue();
        }
    }

    @Nested
    @DisplayName("legacy rows")
    class Legacy {

        private CourseCatalogOfferEntity legacy(boolean active, LocalDateTime expiresAt) {
            return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(3L).active(active).deleted(false)
                    .publicationExpiresAt(expiresAt).build();
        }

        @Test
        @DisplayName("an active row with a future date keeps it as a fixed deadline and freezes it on pause")
        void legacyActive_should_keepFixedDeadline_and_freezeOnPause() {
            CourseCatalogOfferEntity offer = legacy(true, NOW.plusHours(2));

            assertThat(at(NOW).effectiveDeadline(offer, CUTOFF)).isEqualTo(NOW.plusHours(2));
            assertThat(offer.getPublicationDurationMinutes()).isNull();

            at(NOW.plusMinutes(30)).pause(offer, CUTOFF);
            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(Duration.ofMinutes(90).toSeconds());

            LocalDateTime reactivation = NOW.plusDays(1);
            at(reactivation).activate(offer, CUTOFF);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(reactivation.plusMinutes(90));
            assertThat(offer.getPublicationDurationMinutes()).isNull();
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        @DisplayName("decision 18: a fixed-date row cannot be restarted and keeps its date")
        void legacyFixedDate_should_rejectRestart(boolean active) {
            CourseCatalogOfferEntity offer = legacy(active, NOW.plusHours(2));

            assertUpdateNotAllowedOn(() -> at(NOW).restart(offer, CUTOFF), RESTART_FIELD,
                    MarketErrorCode.VALIDATION_INVALID_VALUE);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(NOW.plusHours(2));
            assertThat(offer.getPublicationDurationMinutes()).isNull();
            assertThat(offer.getActive()).isEqualTo(active);
        }

        @Test
        @DisplayName("a fixed-date row moves to the duration model when the duration is changed")
        void legacyFixedDate_should_restartWithExplicitDuration_when_durationChanged() {
            CourseCatalogOfferEntity offer = legacy(true, NOW.plusHours(2));
            LocalDateTime edit = NOW.plusMinutes(10);

            at(edit).changeDuration(offer, 300, CUTOFF);

            assertThat(offer.getPublicationDurationMinutes()).isEqualTo(300);
            assertThat(offer.getPublicationActivatedAt()).isEqualTo(edit);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(edit.plusMinutes(300));
        }

        @Test
        @DisplayName("an inactive row frozen by the migration runs its balance only after activation")
        void legacyInactive_should_runFrozenBalance_after_activation() {
            CourseCatalogOfferEntity offer = legacy(false, NOW.plusHours(2));
            offer.setPublicationRemainingSeconds(3000L);
            LocalDateTime activation = NOW.plusHours(5);

            at(activation).activate(offer, CUTOFF);

            assertThat(offer.getPublicationExpiresAt()).isEqualTo(activation.plusMinutes(50));
        }

        @Test
        @DisplayName("an inactive row not frozen by the migration freezes expires_at minus now on activation")
        void legacyInactive_should_freezeFromDeadline_when_notMigrated() {
            CourseCatalogOfferEntity offer = legacy(false, NOW.plusHours(2));

            at(NOW).activate(offer, CUTOFF);

            assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(7200L);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(NOW.plusHours(2));
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        @DisplayName("a row with a past date is expired for good")
        void legacyPastDate_should_beExpiredForGood(boolean active) {
            CourseCatalogOfferEntity offer = legacy(active, NOW.minusMinutes(1));

            assertThat(at(NOW).evaluateExpiry(offer, CUTOFF)).isTrue();
            assertThat(offer.getPublicationExpiredAt()).isEqualTo(NOW.minusMinutes(1));
            assertRejectedAsExpired(() -> at(NOW).activate(offer, CUTOFF));
        }

        @Test
        @DisplayName("a row without a date runs until cohort end and stores the cutoff on first consult")
        void legacyNoDate_should_snapshotCutoff_on_firstConsult() {
            CourseCatalogOfferEntity offer = legacy(true, null);

            assertThat(at(NOW).evaluateExpiry(offer, CUTOFF)).isFalse();

            assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(CUTOFF);
            assertThat(offer.getPublicationRemainingSeconds()).isNull();
            assertThat(at(NOW).effectiveDeadline(offer, CUTOFF.plusDays(1))).isEqualTo(CUTOFF);
        }

        @Test
        @DisplayName("an inactive row without a date stores the cutoff on its first activation")
        void legacyInactiveNoDate_should_snapshotCutoff_on_activation() {
            CourseCatalogOfferEntity offer = legacy(false, null);

            at(NOW).activate(offer, CUTOFF);

            assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(CUTOFF);
            assertThat(offer.getPublicationExpiresAt()).isEqualTo(CUTOFF);
        }
    }
}
