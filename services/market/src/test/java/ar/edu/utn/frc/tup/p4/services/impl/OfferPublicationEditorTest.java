package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Unit tests of the management write-path wiring (Task #9331): which policy
 * transition each edit request selects, the D12 order of the status change
 * and the publication read model. The clock is fixed; the cutoff resolver
 * is not consulted by these methods.
 */
@DisplayName("OfferPublicationEditor: edit decision table, status order and read model")
class OfferPublicationEditorTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 16, 10, 0);
    private static final LocalDateTime CUTOFF = START.plusDays(10);
    private static final LocalDateTime LATER_CUTOFF = START.plusDays(20);

    private static OfferPublicationEditor at(LocalDateTime instant, boolean ttlBoostEnabled) {
        Clock clock = Clock.fixed(instant.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        return new OfferPublicationEditor(new OfferPublicationPolicy(clock), mock(CohortCutoffResolver.class),
                new TtlBoostPolicy(ttlBoostEnabled), clock);
    }

    private static OfferPublicationEditor at(LocalDateTime instant) {
        return at(instant, true);
    }

    private static CourseCatalogOfferEntity created(Boolean active, Integer minutes) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(1L).customName("Escudo")
                .itemType(ItemType.SHIELD).build();
        at(START).create(offer, active, minutes, CUTOFF);
        return offer;
    }

    @Test
    @DisplayName("create: an omitted active flag keeps the historical default and starts the clock")
    void createDefaultsToActive() {
        CourseCatalogOfferEntity offer = created(null, 60);

        assertThat(offer.getActive()).isTrue();
        assertThat(offer.getPublicationActivatedAt()).isEqualTo(START);
        assertThat(offer.getPublicationExpiresAt()).isEqualTo(START.plusMinutes(60));
    }

    @Test
    @DisplayName("edit without the duration key: a toggle pauses, keeps the balance and never re-snapshots")
    void toggleWithoutDurationKeyKeepsBalanceAndCutoff() {
        CourseCatalogOfferEntity offer = created(true, 60);

        at(START.plusMinutes(10)).applyEdit(offer, CatalogOfferUpdateDto.builder().active(false).build(), LATER_CUTOFF);

        assertThat(offer.getActive()).isFalse();
        assertThat(offer.getPublicationRemainingSeconds()).isEqualTo(50 * 60L);
        assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(CUTOFF);
    }

    @Test
    @DisplayName("edit with the same duration: re-snapshots the cutoff and keeps the running balance")
    void sameDurationReSnapshots() {
        CourseCatalogOfferEntity offer = created(true, 60);

        at(START.plusMinutes(10)).applyEdit(offer, CatalogOfferUpdateDto.builder()
                .publicationDurationMinutes(60).build(), LATER_CUTOFF);

        assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(LATER_CUTOFF);
        assertThat(offer.getPublicationExpiresAt()).isEqualTo(START.plusMinutes(60));
    }

    @Test
    @DisplayName("edit with an explicit null duration on an offer with own duration: changes to until the cohort ends")
    void explicitNullDurationIsAChange() {
        CourseCatalogOfferEntity offer = created(true, 60);
        CatalogOfferUpdateDto request = new CatalogOfferUpdateDto();
        request.setPublicationDurationMinutes(null);

        at(START.plusMinutes(10)).applyEdit(offer, request, LATER_CUTOFF);

        assertThat(offer.getPublicationDurationMinutes()).isNull();
        assertThat(offer.getPublicationExpiresAt()).isEqualTo(LATER_CUTOFF);
    }

    @Test
    @DisplayName("edit with a different duration: restarts with the new value")
    void differentDurationRestarts() {
        CourseCatalogOfferEntity offer = created(true, 60);

        at(START.plusMinutes(10)).applyEdit(offer, CatalogOfferUpdateDto.builder()
                .publicationDurationMinutes(120).build(), CUTOFF);

        assertThat(offer.getPublicationDurationMinutes()).isEqualTo(120);
        assertThat(offer.getPublicationExpiresAt()).isEqualTo(START.plusMinutes(130));
    }

    @Test
    @DisplayName("edit with the same duration and restart_publication=true: restarts the full duration")
    void sameDurationWithRestartRestarts() {
        CourseCatalogOfferEntity offer = created(true, 60);

        at(START.plusMinutes(10)).applyEdit(offer, CatalogOfferUpdateDto.builder()
                .publicationDurationMinutes(60).restartPublication(true).build(), CUTOFF);

        assertThat(offer.getPublicationExpiresAt()).isEqualTo(START.plusMinutes(70));
    }

    @Test
    @DisplayName("edit with restart_publication=false and no duration key: keeps the balance")
    void restartFalseKeepsTheBalance() {
        CourseCatalogOfferEntity offer = created(true, 60);

        at(START.plusMinutes(10)).applyEdit(offer, CatalogOfferUpdateDto.builder()
                .restartPublication(false).build(), LATER_CUTOFF);

        assertThat(offer.getPublicationExpiresAt()).isEqualTo(START.plusMinutes(60));
        assertThat(offer.getPublicationCohortCutoffAt()).isEqualTo(CUTOFF);
    }

    @Test
    @DisplayName("status: an expired TTL boost is rejected as expired before the TTL boost flag (D12)")
    void expiredIsRejectedBeforeTheTtlBoostFlag() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(3L).customName("Boost")
                .itemType(ItemType.BOOST_XP).boostMode(BoostMode.TTL).build();
        at(START, true).create(offer, true, 30, CUTOFF);
        OfferPublicationEditor later = at(START.plusMinutes(31), false);
        later.applyStatus(offer, false, CUTOFF);

        assertThatThrownBy(() -> later.applyStatus(offer, true, CUTOFF))
                .isInstanceOfSatisfying(OfferUpdateNotAllowedException.class, ex -> assertThat(ex.getCode())
                        .isEqualTo(MarketErrorCode.MARKET_OFFER_EXPIRED_NOT_REACTIVABLE));
    }

    @Test
    @DisplayName("status: a paused live TTL boost keeps the existing flag rejection")
    void liveTtlBoostKeepsTheFlagRejection() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(4L).customName("Boost")
                .itemType(ItemType.BOOST_XP).boostMode(BoostMode.TTL).build();
        at(START, true).create(offer, false, 30, CUTOFF);

        assertThatThrownBy(() -> at(START, false).applyStatus(offer, true, CUTOFF))
                .isInstanceOf(CatalogValidationException.class);
        assertThat(offer.getActive()).isFalse();
    }

    @Test
    @DisplayName("read model: a paused balance is frozen and an inactive offer has no running deadline")
    void describePausedOffer() {
        CourseCatalogOfferEntity offer = created(false, 90);

        OfferPublicationEditor.PublicationView view = at(START.plusDays(2)).describe(offer, CUTOFF);

        assertThat(view.expiresAt()).isNull();
        assertThat(view.durationMinutes()).isEqualTo(90);
        assertThat(view.remainingMinutes()).isEqualTo(90L);
        assertThat(view.expiredAt()).isNull();
    }

    @Test
    @DisplayName("read model: an active balance runs and is rounded down to whole minutes")
    void describeActiveOffer() {
        CourseCatalogOfferEntity offer = created(true, 60);

        OfferPublicationEditor.PublicationView view = at(START.plusSeconds(61)).describe(offer, CUTOFF);

        assertThat(view.expiresAt()).isEqualTo(START.plusMinutes(60));
        assertThat(view.remainingMinutes()).isEqualTo(58L);
    }

    @Test
    @DisplayName("read model: the deadline is the earliest of the own deadline and the current cutoff")
    void describeUsesTheCurrentCutoff() {
        CourseCatalogOfferEntity offer = created(true, 60);

        assertThat(at(START).describe(offer, START.plusMinutes(30)).expiresAt()).isEqualTo(START.plusMinutes(30));
    }

    @Test
    @DisplayName("read model: without own duration the remaining balance is null; once expired it is 0")
    void describeWithoutDurationAndExpired() {
        assertThat(at(START).describe(created(true, null), CUTOFF).remainingMinutes()).isNull();

        CourseCatalogOfferEntity expired = created(true, 30);
        OfferPublicationEditor later = at(START.plusMinutes(45));
        later.applyStatus(expired, false, CUTOFF);
        OfferPublicationEditor.PublicationView view = later.describe(expired, CUTOFF);

        assertThat(view.expiredAt()).isEqualTo(START.plusMinutes(30));
        assertThat(view.remainingMinutes()).isZero();
    }
}
