package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferExpiredException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotAvailableException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.models.enums.CatalogSort;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.repositories.CatalogOfferSpecification;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.StorefrontCatalogService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of StorefrontCatalogService.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class StorefrontCatalogServiceImpl implements StorefrontCatalogService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(StorefrontCatalogServiceImpl.class);

    /**
     * Params key of the offer identifier (US-9515).
     */
    private static final String OFFER_ID_PARAM = "offerId";

    /**
     * Roles that see any offer detail without enrollment or assignment
     *     checks.
     */
    private static final Set<UserRole> DETAIL_BYPASS_ROLES =
            Set.copyOf(EnumSet.of(UserRole.ADMIN, UserRole.GESTOR, UserRole.MS));

    /**
     * Roles that see the course listing without the enrollment check
     * (US-5214 T05). GESTOR is left out until vault Q-024 decides what it is.
     */
    private static final Set<UserRole> LISTING_BYPASS_ROLES =
            Set.copyOf(EnumSet.of(UserRole.ADMIN, UserRole.MS));

    /**
     * Orderings the storefront offers, the same as the management catalog's
     *     plus {@code featured} (most purchased first, also the default; the
     *     same order as {@code sold}).
     */
    private static final Set<CatalogSort> STOREFRONT_SORTS = Set.copyOf(EnumSet.of(CatalogSort.FEATURED,
            CatalogSort.RECENT, CatalogSort.SOLD, CatalogSort.PRICE_ASC, CatalogSort.PRICE_DESC, CatalogSort.NAME));

    /**
     * Repository for catalog offers.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Service for verifying that the course market is enabled (US-7362).
     */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /**
     * Service requiring student or professor membership with appropriate
     * access level (US-7369, US-7373).
     */
    private final CourseMembershipService courseMembershipService;

    /**
     * Mapper for building configuration DTOs.
     */
    private final OfferConfigurationMapper configurationMapper;

    /**
     * Clock used to evaluate publication expiry deterministically.
     */
    private final Clock clock;

    /**
     * Current cohort cutoff (Task #9331 decision 19): one memoized
     * {@code GET /course-cohorts/{id}} per request, failing closed.
     */
    private final CohortCutoffResolver cohortCutoffResolver;

    /**
     * Client for querying LLM capacity pool details.
     */
    private final LlmCreditMarketClient llmCreditMarketClient;

    /**
     * Effective life cap (PAR-12) of the cohort, owned by Courses; read best
     * effort to flag life packs that can never be bought (issue #377).
     */
    private final GatewayCourseLifeParametersClient courseLifeParametersClient;

    /**
     * Creates the robot skin offers of the course the first time the catalog
     * is listed.
     */
    private final RobotSkinOfferSeeder robotSkinOfferSeeder;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponseDto<StorefrontOfferDto> getCourseCatalog(UUID organizationId, String courseId, String studentId,
                                                                CatalogListQuery query, Set<UserRole> roles) {
        requireUserId(studentId, courseId);
        courseMarketAvailabilityService.requireEnabled(courseId, studentId);
        if (!UserRole.hasAny(roles, LISTING_BYPASS_ROLES)) {
            courseMembershipService.requireStudent(courseId, studentId);
        }
        CatalogSort sort = CatalogListing.sortOf(query.sort(), STOREFRONT_SORTS);
        CatalogListing.requirePaging(query.page(), query.size());
        Integer budget = query.affordableUpTo();
        if (budget != null && budget < 0) {
            throw CatalogListing.invalid("affordable_up_to", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        LocalDateTime cutoff = cohortCutoffResolver.currentCutoff(courseId);

        LocalDateTime now = LocalDateTime.now(clock);
        if (cutoff != null && !cutoff.isAfter(now)) {
            // The cohort cutoff limits every offer of the course alike.
            return CatalogListing.empty(query);
        }
        robotSkinOfferSeeder.ensureOffers(organizationId, courseId);
        CourseMaxLives maxLives = new CourseMaxLives(courseId);
        return CatalogListing.page(offerRepository, CatalogOfferSpecification.storefront(organizationId, courseId,
                query.itemType(), query.search(), budget, sort, now), query,
                entity -> mapToStorefrontOfferDto(entity, cutoff, maxLives));
    }


    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public StorefrontOfferDto getOfferDetail(UUID organizationId, Long itemId, String userId, Set<UserRole> roles) {
        LOGGER.info("Fetching offer detail: itemId={}, userId={}, roles={}", itemId, userId, roles);

        CourseCatalogOfferEntity entity = offerRepository.findIncludingLegacyById(organizationId, itemId)
                .orElseThrow(() -> new OfferNotFoundException("El artículo con ID " + itemId + " no existe.",
                        MarketException.params(OFFER_ID_PARAM, itemId)));

        requireUserIdForRole(userId, entity.getCourseId(), roles);
        courseMarketAvailabilityService.requireEnabled(entity.getCourseId(), userId);
        return detailFor(entity, userId, roles);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public StorefrontOfferDto getOfferDetailForCourse(UUID organizationId, String courseId, Long itemId,
                                                      String userId, Set<UserRole> roles) {
        LOGGER.info("Fetching course offer detail: courseId={}, itemId={}, userId={}", courseId, itemId, userId);

        requireUserIdForRole(userId, courseId, roles);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);

        CourseCatalogOfferEntity entity = offerRepository.findIncludingLegacyByIdAndCourseId(organizationId, itemId, courseId)
                .orElseThrow(() -> new OfferNotFoundException(
                        "El artículo con ID " + itemId + " no existe en el curso " + courseId + ".",
                        MarketException.params(OFFER_ID_PARAM, itemId, "courseId", courseId)
                ));

        return detailFor(entity, userId, roles);
    }

    /**
     * Checks access, reads the current cohort cutoff and maps the detail;
     * a student is also refused an expired offer.
     *
     * @param entity the catalog offer entity
     * @param userId user identifier
     * @param roles roles of the authenticated principal
     * @return populated StorefrontOfferDto
     */
    private StorefrontOfferDto detailFor(CourseCatalogOfferEntity entity, String userId, Set<UserRole> roles) {
        boolean studentView = validateOfferAccess(entity, userId, roles);
        LocalDateTime cutoff = cohortCutoffResolver.currentCutoff(entity.getCourseId());
        if (studentView) {
            requireNotExpired(entity, cutoff);
        }
        return mapToStorefrontOfferDto(entity, cutoff, new CourseMaxLives(entity.getCourseId()));
    }

    /**
     * Validates user access to the offer based on role, course enrollment,
     * and active status.
     *
     * @param entity the catalog offer entity
     * @param userId user identifier
     * @param roles roles of the authenticated principal
     * @return true when the student view applies (expiry is enforced)
     */
    private boolean validateOfferAccess(CourseCatalogOfferEntity entity, String userId, Set<UserRole> roles) {
        if (UserRole.hasAny(roles, DETAIL_BYPASS_ROLES)) {
            requireUserId(userId, entity.getCourseId());
            return false;
        }

        if (roles.contains(UserRole.PROFESSOR)) {
            validateProfessorAccess(entity, userId);
            return false;
        }

        validateStudentAccess(entity, userId);
        return true;
    }

    /**
     * Denies a missing or blank user id even for a role that skips the
     * enrollment check, so a service with {@code MS} cannot turn a blank
     * {@code X-User-Id} into access (US-5214 T05, as T03 requires).
     *
     * @param userId user identifier from the Gateway
     * @param courseId course the request is about
     */
    private static void requireUserId(String userId, String courseId) {
        if (userId == null || userId.isBlank()) {
            LOGGER.warn("Access denied: no user id for an administrative read of course {}", courseId);
            throw new StudentNotEnrolledException(userId, courseId);
        }
    }

    /**
     * Ensures the request carries a non-blank user id before querying Cursos,
     * preserving existing exception types per role (US-7362).
     *
     * @param userId user identifier
     * @param courseId course the request is about
     * @param roles roles of the authenticated principal
     */
    private static void requireUserIdForRole(String userId, String courseId, Set<UserRole> roles) {
        if (userId == null || userId.isBlank()) {
            if (roles != null && roles.contains(UserRole.PROFESSOR)
                    && !UserRole.hasAny(roles, DETAIL_BYPASS_ROLES)) {
                LOGGER.warn("Access denied: no user id for course {}", courseId);
                throw new ProfessorNotAssignedToCourseException(
                        "El docente no está asignado al curso " + courseId,
                        MarketException.params("courseId", courseId)
                );
            }
            LOGGER.warn("Access denied: no user id for course {}", courseId);
            throw new StudentNotEnrolledException(userId, courseId);
        }
    }

    /**
     * Validates professor assignment and read access for course catalog
     * offers (US-7373).
     *
     * @param entity catalog offer entity
     * @param userId professor identifier
     */
    private void validateProfessorAccess(CourseCatalogOfferEntity entity, String userId) {
        courseMembershipService.requireProfessor(entity.getCourseId(), userId, CourseAccessLevel.READ);
    }

    /**
     * Validates student enrollment and item active state, in that order, as
     * the purchase does. Enrollment needs a {@code STUDENT} who may read the
     * cohort (US-7369); a missing or blank user id is denied instead of
     * skipping the check (US-5214 T03).
     *
     * @param entity catalog offer entity
     * @param userId student identifier
     */
    private void validateStudentAccess(CourseCatalogOfferEntity entity, String userId) {
        courseMembershipService.requireStudent(entity.getCourseId(), userId);

        if (!entity.isEffectivelyActive()) {
            LOGGER.info("Item {} in course {} is deactivated and not available for students",
                    entity.getId(), entity.getCourseId());
            throw new OfferNotAvailableException("El artículo solicitado no se encuentra disponible.",
                    MarketException.params(OFFER_ID_PARAM, entity.getId()));
        }
    }

    /**
     * Refuses an offer past its own deadline, its stored or current cohort
     * cutoff, or marked as expired: {@code catalog-offer-expired}
     * (US-5219 T04, Task #9331).
     *
     * @param entity catalog offer entity
     * @param cutoff current cohort cutoff
     */
    private void requireNotExpired(CourseCatalogOfferEntity entity, LocalDateTime cutoff) {
        if (OfferPublicationAvailability.isExpired(entity, cutoff, LocalDateTime.now(clock))) {
            LOGGER.info("Item {} in course {} expired (deadline {}, cohort cutoff {}) and is not available "
                    + "for students", entity.getId(), entity.getCourseId(), entity.getPublicationExpiresAt(), cutoff);
            throw new CatalogOfferExpiredException(
                    String.format("La oferta con id '%s' ha caducado.", entity.getId()),
                    MarketException.params(OFFER_ID_PARAM, entity.getId()));
        }
    }

    /**
     * Maps an entity to the student-facing DTO with its effective deadline.
     *
     * @param entity the catalog offer entity
     * @param cutoff current cohort cutoff
     * @param maxLives lazy reading of the course life cap, shared by the whole request
     * @return populated StorefrontOfferDto
     */
    private StorefrontOfferDto mapToStorefrontOfferDto(CourseCatalogOfferEntity entity, LocalDateTime cutoff,
                                                       CourseMaxLives maxLives) {
        OfferConfigurationDto configDto = configurationMapper.toDto(entity);
        Integer packagesAvailable = null;
        if (entity.getItemType() == ItemType.AI_CREDITS) {
            packagesAvailable = queryPackagesAvailable(entity);
            if (configDto != null) {
                configDto.setCreditsQuantity(entity.getCreditsQuantity());
                configDto.setPackagesAvailable(packagesAvailable);
            }
        }

        return StorefrontOfferDto.builder()
                .robotSkinId(RobotSkins.skinIdOfOffer(entity.getItemType(), entity.getTemplateId()))
                .creditsQuantity(entity.getItemType() == ItemType.AI_CREDITS ? entity.getCreditsQuantity() : null)
                .packagesAvailable(packagesAvailable)
                .exceedsLifeCap(entity.getItemType() == ItemType.LIFE
                        ? maxLives.isExceededBy(PurchaseOrderServiceImpl.requestedLives(entity)) : null)
                .id(entity.getId())
                .courseId(entity.getCourseId())
                .templateId(entity.getTemplateId())
                .itemType(entity.getItemType())
                .name(entity.getCustomName())
                .description(entity.getCustomDescription())
                .coinPrice(entity.getCoinPrice())
                .totalStock(entity.getTotalStock())
                .availableStock(entity.getAvailableStock())
                .limitedStock(entity.getTotalStock() != null)
                .active(entity.isEffectivelyActive())
                .status(entity.isEffectivelyActive() ? "ACTIVE" : "INACTIVE")
                .icon(resolveIcon(entity.getItemType(), entity.getTemplateId()))
                .iconShape(entity.getIconShape())
                .iconVariant(entity.getIconVariant())
                .badgeLabel(resolveBadgeLabel(entity.getItemType()))
                .configuration(configDto)
                .publicationExpiresAt(OfferPublicationAvailability.shownDeadline(entity, cutoff))
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    /**
     * Resolves the default visual icon for an item type.
     *
     * @param itemType category of item
     * @param templateId template of the offer, which picks the icon of a robot skin
     * @return icon string
     */
    private String resolveIcon(ItemType itemType, String templateId) {
        if (itemType == null) {
            return "chest";
        }
        return switch (itemType) {
            case SHIELD -> "shield-rune";
            case BOOST_XP -> "potion-violet";
            case BOOST_COINS -> "coin-magnet";
            case LIFE -> "heart-flask";
            case AI_CREDITS -> "brain";
            case ROBOT_SKIN -> RobotSkins.ofTemplate(templateId).map(RobotSkins.Skin::icon).orElse("robot-skin");
        };
    }

    /**
     * Resolves the badge display label for an item type.
     *
     * @param itemType category of item
     * @return badge label
     */
    private String resolveBadgeLabel(ItemType itemType) {
        if (itemType == null) {
            return "Ítem";
        }
        return switch (itemType) {
            case SHIELD -> "Escudo";
            case BOOST_XP -> "Boost XP";
            case BOOST_COINS -> "Boost Monedas";
            case LIFE -> "Vida";
            case AI_CREDITS -> "Créditos IA";
            case ROBOT_SKIN -> "Skin de robot";
        };
    }

    /**
     * Reads packages available from LLM capacity pool best effort.
     * If the call fails or pool is null, returns null without breaking the view.
     *
     * @param entity the catalog offer entity
     * @return packages available, or null
     */
    private Integer queryPackagesAvailable(CourseCatalogOfferEntity entity) {
        if (llmCreditMarketClient == null || entity.getCapacityPoolId() == null) {
            return null;
        }
        try {
            LlmPoolDto pool = llmCreditMarketClient.getPool(
                    entity.getOrganizationId(), entity.getCourseId(), entity.getCapacityPoolId());
            return pool != null ? pool.packagesFor(entity.getCreditsQuantity()) : null;
        } catch (Exception ex) {
            LOGGER.warn("Failed to query LLM capacity pool {} for offer {}: {}",
                    entity.getCapacityPoolId(), entity.getId(), ex.getMessage());
            return null;
        }
    }

    /**
     * Course life cap read at most once per request, and only when a life
     * offer asks for it. Best effort: when Courses cannot prove the limit the
     * value stays unknown and the listing is not failed.
     */
    private final class CourseMaxLives {

        /**
         * Course whose cap is read.
         */
        private final String courseId;

        /**
         * Whether the read was already attempted.
         */
        private boolean attempted;

        /**
         * Cap read from Courses, null while unknown.
         */
        private Integer value;

        /**
         * Creates the lazy reading.
         *
         * @param course course whose cap is read
         */
        private CourseMaxLives(String course) {
            this.courseId = course;
        }

        /**
         * Tells whether a pack of {@code lives} can never be bought.
         *
         * @param lives lives the offer grants
         * @return true above the cap, false within it, null when unknown
         */
        private Boolean isExceededBy(int lives) {
            if (!attempted) {
                attempted = true;
                try {
                    value = courseLifeParametersClient.getMaxLives(courseId);
                } catch (CourseServiceUnavailableException ex) {
                    LOGGER.warn("Failed to read the life cap of course {}", courseId, ex);
                }
            }
            return value == null ? null : lives > value;
        }
    }
}
