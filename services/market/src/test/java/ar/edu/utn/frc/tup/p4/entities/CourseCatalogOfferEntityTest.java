package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link CourseCatalogOfferEntity} business and temporal methods.
 */
class CourseCatalogOfferEntityTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 1, 12, 0, 0);

    @Test
    @DisplayName("isExpiredAt: a final expiry marker is expired whatever the deadline says")
    void isExpiredAtReturnsTrueWhenFinalExpiryMarked() {
        CourseCatalogOfferEntity withFutureDeadline = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .publicationExpiresAt(NOW.plusDays(1))
                .publicationExpiredAt(NOW.minusMinutes(5))
                .build();
        CourseCatalogOfferEntity withoutDeadline = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .publicationExpiredAt(NOW.minusMinutes(5))
                .build();

        assertThat(withFutureDeadline.isExpiredAt(NOW)).isTrue();
        assertThat(withoutDeadline.isExpiredAt(NOW)).isTrue();
    }

    @Test
    @DisplayName("isExpiredAt: null publicationExpiresAt returns false")
    void isExpiredAtReturnsFalseWhenNoTtl() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .publicationExpiresAt(null)
                .build();

        assertThat(offer.isExpiredAt(NOW)).isFalse();
    }

    @Test
    @DisplayName("isExpiredAt: future publicationExpiresAt returns false")
    void isExpiredAtReturnsFalseWhenFuture() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .publicationExpiresAt(NOW.plusSeconds(1))
                .build();

        assertThat(offer.isExpiredAt(NOW)).isFalse();
    }

    @Test
    @DisplayName("isExpiredAt: exact boundary instant returns true")
    void isExpiredAtReturnsTrueAtExactBoundary() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .publicationExpiresAt(NOW)
                .build();

        assertThat(offer.isExpiredAt(NOW)).isTrue();
    }

    @Test
    @DisplayName("isExpiredAt: past publicationExpiresAt returns true")
    void isExpiredAtReturnsTrueWhenPast() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .publicationExpiresAt(NOW.minusMinutes(5))
                .build();

        assertThat(offer.isExpiredAt(NOW)).isTrue();
    }

    @Test
    @DisplayName("isPublishedAt: returns true only when active, not deleted, and not expired")
    void isPublishedAtCombinesStateAndExpiration() {
        CourseCatalogOfferEntity activeNotExpired = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .active(true)
                .deleted(false)
                .publicationExpiresAt(NOW.plusHours(1))
                .build();
        assertThat(activeNotExpired.isPublishedAt(NOW)).isTrue();

        CourseCatalogOfferEntity activeExpired = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .active(true)
                .deleted(false)
                .publicationExpiresAt(NOW.minusSeconds(1))
                .build();
        assertThat(activeExpired.isPublishedAt(NOW)).isFalse();

        CourseCatalogOfferEntity inactive = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .active(false)
                .deleted(false)
                .publicationExpiresAt(NOW.plusHours(1))
                .build();
        assertThat(inactive.isPublishedAt(NOW)).isFalse();

        CourseCatalogOfferEntity deleted = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .active(true)
                .deleted(true)
                .publicationExpiresAt(NOW.plusHours(1))
                .build();
        assertThat(deleted.isPublishedAt(NOW)).isFalse();
    }

    @Test
    @DisplayName("unitsPerPurchase: a life delivers its livesGranted, any other item one unit")
    void unitsPerPurchaseUsesLivesGrantedOnlyForLives() {
        assertThat(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.LIFE).livesGranted(3).build()
                .unitsPerPurchase()).isEqualTo(3);
        assertThat(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.SHIELD).livesGranted(3).build()
                .unitsPerPurchase()).isEqualTo(1);
    }

    @Test
    @DisplayName("unitsPerPurchase: a life with a missing or non-positive livesGranted is returned as stored")
    void unitsPerPurchaseKeepsInvalidLivesVisible() {
        assertThat(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.LIFE).build()
                .unitsPerPurchase()).isNull();
        assertThat(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.LIFE).livesGranted(0).build()
                .unitsPerPurchase()).isZero();
    }
}
