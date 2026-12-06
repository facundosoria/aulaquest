package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.models.AiCreditOfferRef;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.models.enums.CatalogPurpose;
import ar.edu.utn.frc.tup.p4.models.enums.CatalogSort;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CatalogOfferSpecification;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OfferPurposeSpecification;
import ar.edu.utn.frc.tup.p4.services.CatalogOfferNoticeService;
import ar.edu.utn.frc.tup.p4.services.CourseCatalogManageService;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Service implementation for managing course catalog offerings.
 */
@Service
@SuppressWarnings("PMD.GodClass")
@RequiredArgsConstructor
public class CourseCatalogManageServiceImpl implements CourseCatalogManageService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseCatalogManageServiceImpl.class);

    /**
     * Params key of the offer identifier (US-9515).
     */
    private static final String OFFER_ID_PARAM = "offerId";

    /**
     * Shown to the teacher when LLM has no pool for an AI credits offer
     * being activated.
     */
    private static final String AI_CREDITS_POOL_MISSING =
            "El cupo de créditos de IA de esta oferta todavía no está reservado, así que no se puede activar.";

    /** Error code when capacity pool is not found in LLM market. */
    private static final String CAPACITY_POOL_NOT_FOUND = "capacity_pool_not_found";

    /**
     * Roles that list, publish and edit in any course without the instructor
     * assignment check (US-5214 T05). A GESTOR never skips it: it manages
     * the catalog of the cohorts where Cursos lists it as GESTOR.
     */
    private static final Set<UserRole> ASSIGNMENT_BYPASS_ROLES = Set.of(UserRole.ADMIN);

    /**
     * Roles accepted as instructor roles by the course management checks.
     */
    private static final Set<UserRole> INSTRUCTOR_ROLES =
            Set.copyOf(EnumSet.of(UserRole.PROFESSOR, UserRole.ADMIN, UserRole.GESTOR));

    /**
     * Prefix of the denial message for an instructor who does not teach the
     * course; the course id is appended.
     */
    private static final String NOT_ASSIGNED_MESSAGE = "El docente no está asignado al curso ";

    /**
     * Initial value for {@code unitsSold} at publish time.
     */
    private static final int INITIAL_UNITS_SOLD = 0;

    /**
     * Orderings of the management listing; {@code featured} is the
     *     storefront one ({@code sold} is its management name).
     */
    private static final Set<CatalogSort> MANAGE_SORTS =
            Set.copyOf(EnumSet.complementOf(EnumSet.of(CatalogSort.FEATURED)));

    /**
     * Repository for course catalog offerings.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /** Stock and template business rules. */
    private final CatalogOfferRules offerRules;

    /**
     * Service for validating course membership and access levels.
     */
    private final CourseMembershipService courseMembershipService;

    /**
     * Mapper for building configuration DTOs.
     */
    private final OfferConfigurationMapper configurationMapper;

    /**
     * Clock used to stamp the publication instant.
     */
    private final Clock clock;

    /**
     * Guard that rejects any request on a course whose cohort is not ACTIVE
     *     (US-7362).
     */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /**
     * Writes the offer notices to the outbox in the same transaction (US-1052
     *     T02).
     */
    private final CatalogOfferNoticeService offerNoticeService;

    /**
     * Rejects TTL boosts while their flag is off (US-7697 T01).
     */
    private final TtlBoostPolicy ttlBoostPolicy;

    /**
     * Publication duration, activation and cohort cutoff wiring (Task #9331).
     */
    private final OfferPublicationEditor publicationEditor;

    /**
     * Rejects AI credits offers while their flag is off (ai-credits-market T1).
     */
    private final AiCreditsPolicy aiCreditsPolicy;

    /**
     * Client for communicating with the external LLM Credit Market service.
     */
    private final LlmCreditMarketClient llmClient;

    /**
     * Short write transactions around the LLM pool link, which runs outside them.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Courses PAR-12 reader for the life cap of a course; null where no
     * Courses is wired, and then only the fixed limit applies.
     */
    private final GatewayCourseLifeParametersClient courseLifeParametersClient;



    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponseDto<CourseCatalogManageDto> getCourseCatalogForManagement(
            UUID organizationId,
            String courseId,
            CatalogListQuery query,
            String userId,
            Set<UserRole> roles
    ) {
        ItemType itemType = query.itemType();
        LOGGER.info("Fetching course catalog for management: courseId={}, itemType={}, userId={}",
                courseId, itemType, userId);

        requireUserId(courseId, userId, roles);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        validateProfessorAccess(courseId, userId, roles);

        CatalogSort sort = CatalogListing.sortOf(query.sort(), MANAGE_SORTS);
        PublicationState status = PublicationState.fromWire(query.status());
        CatalogPurpose purpose = purposeOf(query.purpose());
        CatalogListing.requirePaging(query.page(), query.size());

        LocalDateTime now = LocalDateTime.now(clock);
        Specification<CourseCatalogOfferEntity> spec = CatalogOfferSpecification.management(organizationId, courseId,
                itemType, query.search(), status == null ? null : status.rank, sort, now);
        if (purpose != null) {
            spec = spec.and(OfferPurposeSpecification.of(purpose, new OfferPurposeSpecification.Flags(
                    ttlBoostPolicy.isEnabled(), aiCreditsPolicy.isChestsEnabled())));
        }
        return CatalogListing.page(offerRepository, spec, query, entity -> mapToManageDto(entity, null));
    }

    /**
     * Resolves the {@code purpose} query parameter (tpi-market#353), like
     * {@link PublicationState#fromWire} does with {@code status}.
     *
     * @param raw query value, may be null
     * @return the use to filter by, or null for every offer
     */
    private static CatalogPurpose purposeOf(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return java.util.Arrays.stream(CatalogPurpose.values()).filter(purpose -> purpose.name().equals(raw))
                .findFirst()
                .orElseThrow(() -> CatalogListing.invalid("purpose", MarketErrorCode.VALIDATION_INVALID_VALUE));
    }

    /**
     * {@inheritDoc}
     *
     * <p>Same lookup scope as the edit, without its lock, and the listing's
     * mapping (stored cohort cutoff), so the detail never calls Cursos for
     * the cutoff and equals the offer's listing row.</p>
     */
    @Override
    @Transactional(readOnly = true)
    public CourseCatalogManageDto getOfferForManagement(
            UUID organizationId,
            String courseId,
            Long offerId,
            String userId,
            Set<UserRole> roles
    ) {
        LOGGER.info("Fetching catalog offer for management: courseId={}, offerId={}, userId={}",
                courseId, offerId, userId);

        requireUserId(courseId, userId, roles);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        validateProfessorAccess(courseId, userId, roles);

        CourseCatalogOfferEntity offer = offerRepository
                .findIncludingLegacyByIdAndCourseId(organizationId, offerId, courseId)
                .orElseThrow(() -> offerNotFound(courseId, offerId));
        return mapToManageDto(offer, null);
    }

    /**
     * Publication states the {@code status} filter accepts, with the rank
     * the database orders them by (ACTIVE, INACTIVE, EXPIRED).
     */
    private enum PublicationState {
        /** Published and running. */
        ACTIVE(CatalogOfferSpecification.RANK_ACTIVE),
        /** Paused by the instructor. */
        INACTIVE(CatalogOfferSpecification.RANK_INACTIVE),
        /** Past its deadline or marked as expired for good. */
        EXPIRED(CatalogOfferSpecification.RANK_EXPIRED);

        /** Rank in the listing order. */
        private final int rank;

        PublicationState(int value) {
            this.rank = value;
        }

        /**
         * Resolves the {@code status} query parameter; {@code ALL} and absent
         *     mean no filter.
         *
         * @param raw query value, may be null
         * @return the state to keep, or null for all
         */
        static PublicationState fromWire(String raw) {
            if (raw == null || raw.isBlank() || "ALL".equals(raw)) {
                return null;
            }
            return java.util.Arrays.stream(values()).filter(state -> state.name().equals(raw)).findFirst()
                    .orElseThrow(() -> CatalogListing.invalid("status", MarketErrorCode.VALIDATION_INVALID_VALUE));
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>An AI credits offer is saved inactive, its LLM pool is linked after
     * that transaction commits, and a second short transaction stores the
     * pool and applies the requested activation, so no LLM call holds a
     * connection or the offer's row. When LLM has no pool for the offer yet,
     * the offer stays saved and paused and is returned as is, without pool.</p>
     */
    @Override
    public CourseCatalogManageDto publishOffer(
            UUID organizationId,
            String courseId,
            CatalogOfferPublishDto request,
            String userId,
            Set<UserRole> roles
    ) {
        LOGGER.info("Publishing catalog offer: courseId={}, templateId={}, userId={}",
                courseId, request.getTemplateId(), userId);

        requireUserId(courseId, userId, roles);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        validateProfessorWriteAccess(courseId, userId, roles);

        LocalDateTime publishedAt = LocalDateTime.now(clock);
        offerRules.validateTemplate(request);
        offerRules.validateIcon(request.getItemType(), request.getIconShape(), request.getIconVariant());
        offerRules.requireFixedSkinTerms(request);
        requireNoSkinOfferYet(organizationId, courseId, request);
        aiCreditsPolicy.requireOfferPublishable(request.getItemType());
        ttlBoostPolicy.requirePublishable(request.getItemType(),
                request.getConfiguration() == null ? null : request.getConfiguration().getBoostMode());
        requireLivesWithinCourseCap(courseId, request);
        LocalDateTime cutoff = publicationEditor.currentCutoff(courseId);
        boolean aiCredits = request.getItemType() == ItemType.AI_CREDITS;
        CourseCatalogOfferEntity entity = CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(courseId)
                .templateId(request.getTemplateId())
                .itemType(request.getItemType())
                .customName(request.getCustomName())
                .customDescription(request.getCustomDescription())
                .coinPrice(request.getCoinPrice())
                .totalStock(request.getTotalStock())
                .availableStock(request.getTotalStock())
                .unitsSold(INITIAL_UNITS_SOLD)
                .iconShape(Objects.requireNonNullElse(request.getIconShape(), ItemIcon.DEFAULT_SHAPE))
                .iconVariant(Objects.requireNonNullElse(request.getIconVariant(), ItemIcon.DEFAULT_VARIANT))
                .createdAt(publishedAt)
                .build();
        // An AI credits offer is not sellable until its pool is linked.
        publicationEditor.create(entity, aiCredits ? Boolean.FALSE : request.getActive(),
                request.getPublicationDurationMinutes(), cutoff);

        configurationMapper.applyConfiguration(entity, request.getConfiguration());

        if (!aiCredits) {
            try {
                return transactionTemplate.execute(status -> {
                    CourseCatalogOfferEntity saved = offerRepository.save(entity);
                    offerNoticeService.noticePublished(saved, roles);
                    return mapToManageDto(saved, cutoff, null);
                });
            } catch (DataIntegrityViolationException race) {
                // The auto-seed inserted this skin after the check.
                if (request.getItemType() == ItemType.ROBOT_SKIN
                        && ConstraintViolations.on(race,
                                CourseCatalogOfferEntity.ROBOT_SKIN_PER_COURSE_INDEX)) {
                    throw skinOfferExists(race);
                }
                throw race;
            }
        }

        CourseCatalogOfferEntity saved = transactionTemplate.execute(status -> offerRepository.save(entity));
        LlmPoolDto pool;
        try {
            pool = linkAiCreditPool(saved);
        } catch (CatalogOfferInactiveException ex) {
            // The professor creates the pool after the offer, so no pool yet is
            // the normal first step: keep the offer saved and paused (201) and
            // let the later activation link the pool. updateOffer still answers 409.
            LOGGER.info("Offer {} saved paused: its LLM capacity pool does not exist yet", saved.getId());
            return mapToManageDto(saved, cutoff, null);
        }
        CourseCatalogOfferEntity linked = transactionTemplate.execute(status -> {
            CourseCatalogOfferEntity locked = lockOffer(organizationId, courseId, saved.getId());
            locked.setCapacityPoolId(pool.capacityPoolId());
            if (!Boolean.FALSE.equals(request.getActive())) {
                publicationEditor.applyStatus(locked, true, cutoff);
            }
            CourseCatalogOfferEntity stored = offerRepository.save(locked);
            offerNoticeService.noticePublished(stored, roles);
            return stored;
        });
        return mapToManageDto(linked, cutoff, pool.packagesFor(linked.getCreditsQuantity()));
    }

    /**
     * {@inheritDoc}
     *
     * <p>An AI credits offer still without a pool is linked after the edit
     * transaction commits, outside it, and the pool is stored in a second
     * short transaction. Such an offer cannot be sold meanwhile: a purchase
     * of an offer without a pool is rejected before any charge.</p>
     */
    @Override
    public CourseCatalogManageDto updateOffer(
            UUID organizationId,
            String courseId,
            Long offerId,
            CatalogOfferUpdateDto request,
            String userId,
            Set<UserRole> roles
    ) {
        LOGGER.info("Updating catalog offer: courseId={}, offerId={}, userId={}", courseId, offerId, userId);

        requireUserId(courseId, userId, roles);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        validateProfessorWriteAccess(courseId, userId, roles);
        LocalDateTime cutoff = publicationEditor.currentCutoff(courseId);
        Integer poolPackages = poolPackagesForStockEdit(organizationId, courseId, offerId, request);

        CourseCatalogOfferEntity saved = transactionTemplate.execute(status -> {
            CourseCatalogOfferEntity entity = lockOffer(organizationId, courseId, offerId);

            offerRules.requireMutable(entity);
            offerRules.validateIcon(entity.getItemType(), request.getIconShape(), request.getIconVariant());
            offerRules.requireFixedSkinTerms(entity, request);
            aiCreditsPolicy.requireOfferPublishable(entity.getItemType());

            boolean wasActive = entity.isEffectivelyActive();
            Integer previousTotalStock = entity.getTotalStock();
            Integer previousAvailableStock = entity.getAvailableStock();
            offerRules.applyStockChange(entity, request);
            offerRules.requireAiCreditsStockBacked(entity, previousTotalStock, previousAvailableStock, poolPackages);
            applyMutableFields(entity, request);
            publicationEditor.applyEdit(entity, request, cutoff);
            CourseCatalogOfferEntity edited = offerRepository.save(entity);
            offerNoticeService.noticeReactivated(edited, wasActive, roles);
            return edited;
        });

        if (saved.getItemType() != ItemType.AI_CREDITS || saved.getCapacityPoolId() != null) {
            return mapToManageDto(saved, cutoff, poolPackages);
        }
        LlmPoolDto pool = linkAiCreditPool(saved);
        CourseCatalogOfferEntity linked = transactionTemplate.execute(status -> {
            CourseCatalogOfferEntity locked = lockOffer(organizationId, courseId, offerId);
            locked.setCapacityPoolId(pool.capacityPoolId());
            return offerRepository.save(locked);
        });
        return mapToManageDto(linked, cutoff, pool.packagesFor(linked.getCreditsQuantity()));
    }

    /**
     * A skin has a single offer per course (the system creates it): rejects
     * publishing another.
     *
     * @param organizationId organization of the course
     * @param courseId course
     * @param request publication request
     */
    private void requireNoSkinOfferYet(UUID organizationId, String courseId, CatalogOfferPublishDto request) {
        if (request.getItemType() == ItemType.ROBOT_SKIN
                && offerRepository.findRobotSkinTemplateIdsByCourse(organizationId, courseId)
                        .contains(request.getTemplateId())) {
            throw skinOfferExists(null);
        }
    }

    /**
     * The validation error of a course that already has the offer of a skin.
     *
     * @param cause the integrity violation of the race, null for the check
     * @return the exception both the check and the unique index race answer with
     */
    private static CatalogValidationException skinOfferExists(Throwable cause) {
        return new CatalogValidationException("templateId",
                "The course already has the offer of this skin.", cause);
    }

    /**
     * Locks the offer for a write transaction.
     *
     * @param organizationId organization of the offer
     * @param courseId course of the offer
     * @param offerId offer to lock
     * @return the locked offer
     * @throws CatalogOfferNotFoundException when the course has no such offer
     */
    private CourseCatalogOfferEntity lockOffer(UUID organizationId, String courseId, Long offerId) {
        return offerRepository.findForUpdate(organizationId, offerId, courseId)
                .orElseThrow(() -> offerNotFound(courseId, offerId));
    }

    /**
     * Builds the 404 of an offer the course does not have.
     *
     * @param courseId course of the offer
     * @param offerId missing offer
     * @return the exception to throw
     */
    private static CatalogOfferNotFoundException offerNotFound(String courseId, Long offerId) {
        return new CatalogOfferNotFoundException(
                "No existe la oferta " + offerId + " para el curso " + courseId,
                MarketException.params(OFFER_ID_PARAM, offerId, "courseId", courseId));
    }

    /**
     * Applies the mutable, non-stock fields present in the request; omitted
     *     (null)
     * fields retain their current persisted value.
     *
     * @param entity offer being edited
     * @param request edit request
     */
    private void applyMutableFields(CourseCatalogOfferEntity entity, CatalogOfferUpdateDto request) {
        if (request.getCustomName() != null) {
            entity.setCustomName(request.getCustomName());
        }
        if (request.getCustomDescription() != null) {
            entity.setCustomDescription(request.getCustomDescription());
        }
        if (request.getCoinPrice() != null) {
            entity.setCoinPrice(request.getCoinPrice());
        }
        if (request.getIconShape() != null) {
            entity.setIconShape(request.getIconShape());
        }
        if (request.getIconVariant() != null) {
            entity.setIconVariant(request.getIconVariant());
        }
    }

    /**
     * Validates that the requesting user holds the required instructor role
     * and has read access to the course. An empty role set (for example
     * from a missing or blank roles header) and a missing or blank user id
     * are denied, never skipped (US-5214 T02). An ADMIN skips the assignment
     * check, but not the user id check (US-5214 T05).
     *
     * @param courseId course identifier
     * @param userId user identifier
     * @param roles roles of the requesting user
     */
    private void validateProfessorAccess(String courseId, String userId, Set<UserRole> roles) {
        if (!requiresAssignmentCheck(userId, roles)) {
            return;
        }

        courseMembershipService.requireCourseStaff(courseId, userId, CourseAccessLevel.READ, roles);
    }

    /**
     * Validates that the requesting user may change the course catalog (write
     * access). It applies the same role and user id checks as the read
     *     access,
     * then validates that the user is an assigned professor with write
     *     access.
     *
     * @param courseId course identifier
     * @param userId user identifier
     * @param roles roles of the requesting user
     */
    private void validateProfessorWriteAccess(String courseId, String userId, Set<UserRole> roles) {
        if (!requiresAssignmentCheck(userId, roles)) {
            return;
        }

        courseMembershipService.requireCourseStaff(courseId, userId, CourseAccessLevel.WRITE, roles);
    }

    /**
     * Validates that a user identifier is present before contacting Courses.
     *
     * @param courseId course identifier
     * @param userId user identifier
     * @param roles roles of the requesting user
     */
    private void requireUserId(String courseId, String userId, Set<UserRole> roles) {
        if (userId == null || userId.isBlank()) {
            if (UserRole.hasAny(roles, ASSIGNMENT_BYPASS_ROLES)) {
                LOGGER.warn("Access denied: no user id for an administrative change on course {}", courseId);
            } else {
                LOGGER.warn("Access denied: no user id to check the assignment to course {}", courseId);
            }
            throw new ProfessorNotAssignedToCourseException(NOT_ASSIGNED_MESSAGE + courseId,
                    MarketException.params("courseId", courseId));
        }
    }

    /**
     * Runs the role check that precedes any instructor client call and tells
     * whether the assignment must still be checked. An ADMIN skips the
     * assignment check; any other principal needs an instructor role. The
     * caller has already run {@link #requireUserId}.
     *
     * @param userId user identifier
     * @param roles roles of the requesting user
     * @return true if the instructor client must be asked, false if the
     *     principal skips the assignment check
     */
    private boolean requiresAssignmentCheck(String userId, Set<UserRole> roles) {
        if (UserRole.hasAny(roles, ASSIGNMENT_BYPASS_ROLES)) {
            return false;
        }

        boolean hasRequiredRole = UserRole.hasAny(roles, INSTRUCTOR_ROLES);
        if (!hasRequiredRole) {
            LOGGER.warn("Access denied: User {} with roles {} lacks instructor permissions", userId, roles);
            throw new ProfessorNotAssignedToCourseException("Usuario no posee rol de docente para gestionar este curso");
        }

        return true;
    }

    /**
     * Maps an entity to its management DTO representation.
     *
     * @param entity the catalog offer entity
     * @param cutoff current cohort cutoff, null when not resolved
     * @return management DTO
     */
    private CourseCatalogManageDto mapToManageDto(CourseCatalogOfferEntity entity, LocalDateTime cutoff) {
        return mapToManageDto(entity, cutoff, null);
    }

    private CourseCatalogManageDto mapToManageDto(CourseCatalogOfferEntity entity, LocalDateTime cutoff,
                                                  Integer packagesAvailable) {
        OfferConfigurationDto configDto = configurationMapper.toDto(entity);
        OfferPublicationEditor.PublicationView publication = publicationEditor.describe(entity, cutoff);

        Integer available = packagesAvailable;
        if (available == null && entity.getItemType() == ItemType.AI_CREDITS) {
            available = queryPackagesAvailable(entity);
        }
        if (entity.getItemType() == ItemType.AI_CREDITS && configDto != null) {
            configDto.setCreditsQuantity(entity.getCreditsQuantity());
            configDto.setPackagesAvailable(available);
        }

        return CourseCatalogManageDto.builder()
                .id(entity.getId())
                .courseId(entity.getCourseId())
                .templateId(entity.getTemplateId())
                .itemType(entity.getItemType())
                .name(entity.getCustomName())
                .description(entity.getCustomDescription())
                .coinPrice(entity.getCoinPrice())
                .totalStock(entity.getTotalStock())
                .availableStock(entity.getAvailableStock())
                .unitsSold(entity.getUnitsSold())
                .limitedStock(entity.getTotalStock() != null)
                .active(entity.isEffectivelyActive())
                .status(entity.isEffectivelyActive() ? "ACTIVE" : "INACTIVE")
                .publicationExpiresAt(publication.expiresAt())
                .publicationDurationMinutes(publication.durationMinutes())
                .publicationRemainingMinutes(publication.remainingMinutes())
                .publicationExpiredAt(publication.expiredAt())
                .robotSkinId(RobotSkins.skinIdOfOffer(entity.getItemType(), entity.getTemplateId()))
                .creditsQuantity(entity.getItemType() == ItemType.AI_CREDITS ? entity.getCreditsQuantity() : null)
                .packagesAvailable(available)
                .configuration(configDto)
                .iconShape(entity.getIconShape())
                .iconVariant(entity.getIconVariant())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    /**
     * Links the offer to its LLM capacity pool, outside any transaction. When
     * G03 has not provisioned the pool yet, the offer is left inactive and the
     * professor gets a 409.
     *
     * @param offer committed AI credits offer
     * @return the linked pool
     * @throws CatalogOfferInactiveException when the pool does not exist yet
     * @throws LlmCreditMarketException when LLM failed or refused the link
     */
    private LlmPoolDto linkAiCreditPool(CourseCatalogOfferEntity offer) {
        String offerRef = AiCreditOfferRef.of(offer.getId());
        int creditsQuantity = offer.getCreditsQuantity() != null ? offer.getCreditsQuantity() : 0;
        try {
            return llmClient.linkPool(offer.getOrganizationId(), offer.getCourseId(), offerRef, creditsQuantity);
        } catch (LlmCreditMarketException ex) {
            if (!CAPACITY_POOL_NOT_FOUND.equals(ex.getCode())) {
                throw ex;
            }
            LOGGER.warn("LLM capacity pool not found for offer {}: {}", offer.getId(), ex.getMessage());
            LocalDateTime cutoff = publicationEditor.currentCutoff(offer.getCourseId());
            transactionTemplate.executeWithoutResult(status -> {
                CourseCatalogOfferEntity locked = lockOffer(offer.getOrganizationId(), offer.getCourseId(),
                        offer.getId());
                if (locked.isEffectivelyActive()) {
                    publicationEditor.applyStatus(locked, false, cutoff);
                    offerRepository.save(locked);
                }
            });
            throw new CatalogOfferInactiveException(
                    AI_CREDITS_POOL_MISSING,
                    MarketException.params(OFFER_ID_PARAM, offer.getId()),
                    ex);
        }
    }

    /**
     * Reads the pool packages backing an AI credits stock edit, unlocked.
     *
     * @param organizationId organization of the offer
     * @param courseId course of the offer
     * @param offerId offer being edited
     * @param request edit request
     * @return packages free in the pool, or {@code null} when not applicable
     */
    private Integer poolPackagesForStockEdit(UUID organizationId, String courseId, Long offerId,
            CatalogOfferUpdateDto request) {
        if (!Boolean.TRUE.equals(request.getUnlimitedStock()) && request.getTotalStock() == null) {
            return null;
        }
        // Snapshot read before the lock: a chest or auction can still drain
        // the pool meanwhile, and LLM then rejects that delivery.
        return offerRepository.findIncludingLegacyByIdAndCourseId(organizationId, offerId, courseId)
                .filter(offer -> offer.getItemType() == ItemType.AI_CREDITS)
                .filter(offer -> isStockGrowth(offer, request))
                .map(this::queryPackagesAvailableForEdit)
                .orElse(null);
    }

    /**
     * Checks whether an edit request would grow the available stock of an offer.
     *
     * @param offer current offer snapshot
     * @param request edit request
     * @return true if stock would grow or switch to unlimited
     */
    private boolean isStockGrowth(CourseCatalogOfferEntity offer, CatalogOfferUpdateDto request) {
        if (Boolean.TRUE.equals(request.getUnlimitedStock())) {
            return offer.getTotalStock() != null;
        }
        if (request.getTotalStock() == null) {
            return false;
        }
        // Unlimited to finite is checked too: the new available stock must fit the pool.
        return offer.getTotalStock() == null || request.getTotalStock() > offer.getTotalStock();
    }

    /**
     * Reads the packages left in the offer's pool for stock validation.
     * Fails closed when LLM is unreachable.
     *
     * @param entity AI credits offer
     * @return packages available, or {@code null} when unknown
     * @throws LlmCreditMarketException when LLM is unreachable
     */
    private Integer queryPackagesAvailableForEdit(CourseCatalogOfferEntity entity) {
        if (llmClient == null || entity.getCapacityPoolId() == null) {
            return null;
        }
        try {
            LlmPoolDto pool = llmClient.getPool(
                    entity.getOrganizationId(), entity.getCourseId(), entity.getCapacityPoolId());
            return pool != null ? pool.packagesFor(entity.getCreditsQuantity()) : null;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            LOGGER.warn("Failed to query LLM capacity pool {} for offer {}: {}",
                    entity.getCapacityPoolId(), entity.getId(), ex.getMessage());
            return null;
        }
    }

    /**
     * Reads the packages left in the offer's pool, best effort.
     *
     * @param entity AI credits offer
     * @return packages available, or {@code null} when unknown
     */
    private Integer queryPackagesAvailable(CourseCatalogOfferEntity entity) {
        if (llmClient == null || entity.getCapacityPoolId() == null) {
            return null;
        }
        try {
            LlmPoolDto pool = llmClient.getPool(
                    entity.getOrganizationId(), entity.getCourseId(), entity.getCapacityPoolId());
            return pool != null ? pool.packagesFor(entity.getCreditsQuantity()) : null;
        } catch (RuntimeException ex) {
            LOGGER.warn("Failed to query LLM capacity pool {} for offer {}: {}",
                    entity.getCapacityPoolId(), entity.getId(), ex.getMessage());
            return null;
        }
    }

    /**
     * Rejects a life offer that grants more lives than the course allows: no
     * student could ever buy it (tpi-market#450). Best effort, like the
     * storefront: when Courses cannot prove the cap only the fixed limit of
     * the request applies.
     *
     * @param courseId course of the offer
     * @param request publication request
     * @throws InvalidRequestException above the course cap
     */
    private void requireLivesWithinCourseCap(String courseId, CatalogOfferPublishDto request) {
        Integer lives = request.getConfiguration() == null ? null : request.getConfiguration().getLivesGranted();
        if (request.getItemType() != ItemType.LIFE || lives == null || courseLifeParametersClient == null) {
            return;
        }
        int maxLives;
        try {
            maxLives = courseLifeParametersClient.getMaxLives(courseId);
        } catch (CourseServiceUnavailableException ex) {
            LOGGER.warn("Life cap of course {} unknown, publishing with the fixed limit only", courseId, ex);
            return;
        }
        if (lives > maxLives) {
            throw new InvalidRequestException("configuration.lives_granted",
                    "La oferta da más vidas que el máximo del curso (" + maxLives + ").",
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE, Map.of("max", maxLives));
        }
    }

}
