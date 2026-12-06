package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferOutOfStockException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.OfferStockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link OfferStockService} (`sdd-verify` gap closure, US-138
 * T03 DoD). Relies on the atomic {@code UPDATE ... WHERE availableStock > 0}
 * exposed by {@link CourseCatalogOfferRepository#decrementAvailableStock(Long)}
 * for correctness under concurrency: no {@code @Version} column is added
 * (explicitly out of scope, to avoid touching
 * {@code CourseCatalogManageServiceImpl}).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class OfferStockServiceImpl implements OfferStockService {

    /**
     * Prefix for the generated, non-deterministic reservation id.
     */
    private static final String RESERVATION_ID_PREFIX = "stk-rsv-";

    /**
     * Repository used to run the atomic decrement/increment.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> reserveIfFinite(CourseCatalogOfferEntity offer) {
        if (offer.getAvailableStock() == null) {
            return Optional.empty();
        }

        int updatedRows = offerRepository.decrementAvailableStock(offer.getId());
        if (updatedRows == 0) {
            throw new CatalogOfferOutOfStockException(
                    String.format("La oferta con id '%s' no tiene stock disponible.", offer.getId()),
                    MarketException.params("offerId", offer.getId()));
        }

        return Optional.of(RESERVATION_ID_PREFIX + UUID.randomUUID());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void release(Long offerId) {
        if (offerRepository.incrementAvailableStock(offerId) == 0) {
            log.warn("Stock release rejected for offer {}: no reserved capacity or missing stock counters", offerId);
        }
    }
}
