package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import java.util.Set;
import java.util.UUID;

/**
 * Service interface for managing course catalog offerings
 * from instructor perspective.
 *
 * <p>Every method decides on the roles of the authenticated principal
 * ({@link UserRole#fromAuthorities}), never on the raw {@code X-User-Roles}
 * header: on the two status methods a service with the {@code MS} scope
 * counts as administrative (US-5214 T02, DEC-017), and on list, publish and
 * edit an ADMIN skips the instructor assignment check (US-5214 T05).</p>
 */
public interface CourseCatalogManageService {

    /**
     * Retrieves one page of the course catalog offers for course management.
     * Paused and expired offers are listed too: only the {@code status} filter
     * narrows them down. A {@code purpose} keeps only the offers that use
     * accepts on save (tpi-market#353); an unknown one answers 400.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param query item type, status, purpose, search, ordering ({@code recent},
     *     {@code sold}, {@code price_asc}, {@code price_desc}, {@code name}) and
     *     paging
     * @param userId requesting instructor user ID
     * @param roles roles of the authenticated principal
     * @return the requested page of catalog offers for the course
     */
    PageResponseDto<CourseCatalogManageDto> getCourseCatalogForManagement(
            UUID organizationId,
            String courseId,
            CatalogListQuery query,
            String userId,
            Set<UserRole> roles
    );

    /**
     * Retrieves one offer of the course for management, equal to its row in
     * {@link #getCourseCatalogForManagement}: paused, expired and legacy
     * deleted offers are returned too (tpi-market#353).
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier from the path
     * @param offerId identifier of the offer to read
     * @param userId requesting instructor user ID
     * @param roles roles of the authenticated principal
     * @return management representation of the offer
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException
     *     when the course of the organization has no such offer
     */
    CourseCatalogManageDto getOfferForManagement(
            UUID organizationId,
            String courseId,
            Long offerId,
            String userId,
            Set<UserRole> roles
    );

    /**
     * Publishes a new catalog offer scoped to {@code courseId}.
     *
     * @param organizationId organization of the caller; the offer belongs to it
     * @param courseId course cohort identifier from the path
     * @param request validated publish request
     * @param userId requesting instructor user ID
     * @param roles roles of the authenticated principal
     * @return management representation of the created offer
     */
    CourseCatalogManageDto publishOffer(
            UUID organizationId,
            String courseId,
            CatalogOfferPublishDto request,
            String userId,
            Set<UserRole> roles
    );

    /**
     * Edits the mutable fields of an already-published offer.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier from the path
     * @param offerId identifier of the offer to edit
     * @param request validated edit request
     * @param userId requesting instructor user ID
     * @param roles roles of the authenticated principal
     * @return management representation of the updated offer
     */
    CourseCatalogManageDto updateOffer(
            UUID organizationId,
            String courseId,
            Long offerId,
            CatalogOfferUpdateDto request,
            String userId,
            Set<UserRole> roles
    );
}
