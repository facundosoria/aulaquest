package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.CatalogSort;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Query validation and paging shared by the storefront and management
 * catalog listings. The database filters, orders and pages them, see
 * {@link ar.edu.utn.frc.tup.p4.repositories.CatalogOfferSpecification}.
 */
final class CatalogListing {

    /**
     * Largest page served; a larger request is clamped to it.
     */
    static final int MAX_PAGE_SIZE = CatalogListQuery.MAX_SIZE;

    /**
     * Explanation of every query failure.
     */
    private static final String INVALID_QUERY = "El pedido de listado del catálogo no es válido.";

    /** Minimum valid page size. */
    private static final int MIN_PAGE_SIZE = 1;

    /**
     * Not instantiable: static helpers only.
     */
    private CatalogListing() {
        // Utility class.
    }

    /**
     * Resolves the requested ordering.
     *
     * @param raw wire name, may be null
     * @param allowed orderings this listing offers
     * @return the ordering, or null when none was requested
     */
    static CatalogSort sortOf(String raw, Set<CatalogSort> allowed) {
        if (raw == null) {
            return null;
        }
        return CatalogSort.fromWire(raw).filter(allowed::contains)
                .orElseThrow(() -> invalid("sort", MarketErrorCode.VALIDATION_INVALID_VALUE));
    }

    /**
     * Rejects a page index or size the listing cannot serve.
     *
     * @param page zero-based page index
     * @param size requested page size
     */
    static void requirePaging(int page, int size) {
        if (page < 0) {
            throw invalid("page", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        if (size < MIN_PAGE_SIZE) {
            throw invalid("size", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
    }

    /**
     * Builds a failure on one query parameter.
     *
     * @param field query parameter name
     * @param code stable code of the violation
     * @return the exception to throw
     */
    static InvalidRequestException invalid(String field, MarketErrorCode code) {
        return new InvalidRequestException(field, INVALID_QUERY, code, Map.of());
    }

    /**
     * Reads one page of the listing from the database, or the whole listing
     * when no paging was requested (legacy array response). Only that page
     * is mapped. A page past the last one is empty but keeps the totals.
     *
     * @param repository offer repository
     * @param spec filter and order of the listing
     * @param query requested page
     * @param mapper builds the response item
     * @param <T> response item type
     * @return the page response
     */
    static <T> PageResponseDto<T> page(CourseCatalogOfferRepository repository,
                                       Specification<CourseCatalogOfferEntity> spec, CatalogListQuery query,
                                       Function<CourseCatalogOfferEntity, T> mapper) {
        return PageResponseDto.from(repository.findAll(spec, pageable(query)).map(mapper));
    }

    /**
     * An empty page with the requested paging, for a listing known to have
     * no rows.
     *
     * @param query requested page
     * @param <T> response item type
     * @return the empty page response
     */
    static <T> PageResponseDto<T> empty(CatalogListQuery query) {
        return PageResponseDto.from(new PageImpl<>(List.<T>of(), pageable(query), 0));
    }

    /**
     * Page request of the query, clamped to {@link #MAX_PAGE_SIZE}.
     *
     * @param query requested page
     * @return the page request, unpaged for the legacy complete list
     */
    private static Pageable pageable(CatalogListQuery query) {
        return query.paged()
                ? PageRequest.of(query.page(), Math.min(query.size(), MAX_PAGE_SIZE)) : Pageable.unpaged();
    }
}
