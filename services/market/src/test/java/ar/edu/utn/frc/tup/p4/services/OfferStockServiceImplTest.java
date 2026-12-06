package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferOutOfStockException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.impl.OfferStockServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link OfferStockServiceImpl} (Phase 8, `sdd-verify` gap
 * closure for US-138 T03's DoD: finite-stock offers reserve one unit before
 * the coin hold is requested).
 */
@ExtendWith({MockitoExtension.class, org.springframework.boot.test.system.OutputCaptureExtension.class})
class OfferStockServiceImplTest {

    private static final Long OFFER_ID = 7L;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    private OfferStockServiceImpl offerStockService;

    @BeforeEach
    void setUp() {
        offerStockService = new OfferStockServiceImpl(offerRepository);
    }

    private CourseCatalogOfferEntity offerWithStock(Integer availableStock) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId("COURSE_PROG4_2026")
                .active(true)
                .deleted(false)
                .coinPrice(350)
                .availableStock(availableStock)
                .build();
    }

    // ---- 8.1: null availableStock means unlimited, no DB call ----

    @Test
    @DisplayName("reserveIfFinite: null availableStock returns empty and never touches the repository")
    void reserveIfFinite_shouldReturnEmpty_whenAvailableStockIsNull() {
        Optional<String> result = offerStockService.reserveIfFinite(offerWithStock(null));

        assertTrue(result.isEmpty());
        verifyNoInteractions(offerRepository);
    }

    // ---- 8.2: finite stock, atomic decrement succeeds ----

    @Test
    @DisplayName("reserveIfFinite: finite stock with a successful decrement returns a non-blank reservation id")
    void reserveIfFinite_shouldReturnReservationId_whenDecrementSucceeds() {
        when(offerRepository.decrementAvailableStock(OFFER_ID)).thenReturn(1);

        Optional<String> result = offerStockService.reserveIfFinite(offerWithStock(1));

        assertTrue(result.isPresent());
        assertFalse(result.get().isBlank());
        verify(offerRepository, times(1)).decrementAvailableStock(OFFER_ID);
    }

    // ---- 8.3: finite stock, atomic decrement affects zero rows ----

    @Test
    @DisplayName("reserveIfFinite: a zero-row decrement throws CatalogOfferOutOfStockException")
    void reserveIfFinite_shouldThrowOutOfStock_whenDecrementAffectsNoRows() {
        when(offerRepository.decrementAvailableStock(OFFER_ID)).thenReturn(0);

        CatalogOfferOutOfStockException ex = assertThrows(CatalogOfferOutOfStockException.class,
                () -> offerStockService.reserveIfFinite(offerWithStock(0)));

        assertEquals("La oferta con id '7' no tiene stock disponible.", ex.getMessage());
    }

    // ---- 8.4: release always increments ----

    @Test
    @DisplayName("release: always invokes incrementAvailableStock exactly once")
    void release_shouldIncrementAvailableStock_exactlyOnce() {
        offerStockService.release(OFFER_ID);

        verify(offerRepository, times(1)).incrementAvailableStock(OFFER_ID);
    }
    @Test
    void releaseWarnsWhenNoReservationCanBeReleased(org.springframework.boot.test.system.CapturedOutput output) {
        when(offerRepository.incrementAvailableStock(OFFER_ID)).thenReturn(0);
        offerStockService.release(OFFER_ID);
        org.assertj.core.api.Assertions.assertThat(output.getOut()).contains("Stock release rejected", "7");
    }

}
