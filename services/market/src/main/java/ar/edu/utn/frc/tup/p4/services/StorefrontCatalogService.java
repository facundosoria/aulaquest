package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import java.util.Set;
import java.util.UUID;

/**
 * Service interface for querying the student storefront catalog.
 *
 * <p>Roles always come from the authenticated principal
 * ({@link UserRole#fromAuthorities}), never from the raw
 * {@code X-User-Roles} header, so a service with {@code MS} is recognised
 * and a user can never claim {@code MS} (US-5214 T05).</p>
 */
public interface StorefrontCatalogService {

    /**
     * Retrieves one page of the published catalog offers of a student's course.
     * Unpublished offers are dropped before the filters, the ordering and the
     * totals, so the totals count only what a student can see.
     *
     * @param organizationId organization of the caller
     * @param courseId identifier of the course cohort
     * @param studentId identifier of the requesting student
     * @param query item type, search, ordering ({@code featured} by default,
     *     {@code price_asc}, {@code price_desc},
     *     {@code name}), affordability and paging
     * @param roles roles of the authenticated principal; ADMIN and MS skip
     *     the enrollment check (US-5214 T05)
     * @return the requested page of published offers
     */
    PageResponseDto<StorefrontOfferDto> getCourseCatalog(UUID organizationId, String courseId, String studentId,
                                                         CatalogListQuery query, Set<UserRole> roles);

    /**
     * Retrieves the detailed information of a specific catalog offer (US-098).
     *
     * @param organizationId organization of the caller
     * @param itemId unique identifier of the catalog item/offer
     * @param userId identifier of the requesting user
     * @param roles roles of the authenticated principal
     * @return detailed storefront offer DTO
     */
    StorefrontOfferDto getOfferDetail(UUID organizationId, Long itemId, String userId, Set<UserRole> roles);

    /**
     * Retrieves the detailed information of a specific catalog offer within
     * a course (US-098).
     *
     * @param organizationId organization of the caller
     * @param courseId identifier of the course cohort
     * @param itemId unique identifier of the catalog item/offer
     * @param userId identifier of the requesting user
     * @param roles roles of the authenticated principal
     * @return detailed storefront offer DTO
     */
    StorefrontOfferDto getOfferDetailForCourse(UUID organizationId, String courseId, Long itemId, String userId,
                                               Set<UserRole> roles);
}
