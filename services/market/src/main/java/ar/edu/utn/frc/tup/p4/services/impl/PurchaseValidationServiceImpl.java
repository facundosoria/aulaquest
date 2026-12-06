package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.AccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.OrderRejectionMessageService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of {@link PurchaseValidationService}.
 */
@Service
@RequiredArgsConstructor
public class PurchaseValidationServiceImpl implements PurchaseValidationService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseValidationServiceImpl.class);

    /**
     * Statuses of an order whose lives Accounting has not credited yet, so
     * they are not in {@code currentLives} (US-6268 T02 review).
     */
    private static final Set<OrderStatus> IN_FLIGHT_STATUSES = EnumSet.of(OrderStatus.CREATED,
            OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED, OrderStatus.ITEM_PROVISION_REQUESTED,
            OrderStatus.ITEM_PROVISIONED);

    /**
     * Service requiring a student who may read the cohort (US-7369).
     */
    private final CourseMembershipService courseMembershipService;

    /**
     * Client reading the student's lives from Accounting (US-6268).
     */
    private final AccountingEquipSummaryClient accountingEquipSummaryClient;

    /**
     * Effective life cap (PAR-12) of the cohort, owned by Courses.
     */
    private final GatewayCourseLifeParametersClient courseLifeParametersClient;

    /**
     * Resolves the student-facing message of a full life cap.
     */
    private final OrderRejectionMessageService orderRejectionMessageService;

    /**
     * Repository used to count the student's life orders still in flight.
     */
    private final OrderRepository orderRepository;

    /**
     * Guard that rejects any request on a course whose cohort is not ACTIVE (US-7362).
     */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /**
     * {@inheritDoc}
     */
    @Override
    public void validateStudentCanPurchase(String courseId, String studentId) {
        LOGGER.info("Validating enrollment prior to purchase: studentId={}, courseId={}", studentId, courseId);

        if (studentId == null || studentId.isBlank()) {
            LOGGER.warn("Purchase rejected: no student id to validate enrollment in courseId={}", courseId);
            throw new StudentNotEnrolledException(studentId, courseId);
        }

        courseMarketAvailabilityService.requireEnabled(courseId, studentId);

        try {
            courseMembershipService.requireStudent(courseId, studentId);
        } catch (CourseServiceUnavailableException ex) {
            LOGGER.warn("Courses microservice unavailable: studentId={}, courseId={}", studentId, courseId);
            throw ex;
        } catch (StudentNotEnrolledException ex) {
            LOGGER.warn("Student not enrolled: studentId={}, courseId={}", studentId, courseId);
            throw ex;
        } catch (Exception ex) {
            LOGGER.error("Failed to query course enrollment due to error or timeout: studentId={}, courseId={}",
                    studentId, courseId, ex);
            throw new CourseServiceUnavailableException(ex);
        }

        LOGGER.info("Enrollment validation successful: studentId={} is enrolled in courseId={}", studentId, courseId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void validateLifeCap(UUID organizationId, String courseId, String studentId, int requestedLives) {
        Optional<AccountingEquipSummaryDto> summary;
        try {
            summary = CourseCallOrganization.runAs(organizationId,
                    () -> accountingEquipSummaryClient.getEquipSummary(courseId, studentId));
        } catch (AccountingServiceUnavailableException ex) {
            LOGGER.warn("Accounting unavailable while checking the life cap: studentId={}, courseId={}",
                    studentId, courseId);
            throw ex;
        } catch (RuntimeException ex) {
            LOGGER.error("Failed to read lives from Accounting: studentId={}, courseId={}", studentId, courseId, ex);
            throw new AccountingServiceUnavailableException(ex);
        }

        if (summary.isEmpty()) {
            LOGGER.warn("Life cap not checked, Accounting has no account: studentId={}, courseId={}",
                    studentId, courseId);
            return;
        }

        int maxLives = courseLifeParametersClient.getMaxLives(courseId);
        int currentLives = summary.get().currentLives();
        int livesInFlight = Math.toIntExact(orderRepository.sumLivesInFlight(organizationId, studentId, courseId,
                ItemType.LIFE, IN_FLIGHT_STATUSES));
        int purchasable = (int) Math.max(0L, (long) maxLives - currentLives - livesInFlight);
        if (requestedLives > purchasable) {
            LOGGER.warn("Life purchase rejected before the hold: studentId={}, courseId={}, currentLives={}, "
                            + "livesInFlight={}, maxLives={}, requestedLives={}, purchasableLives={}", studentId,
                    courseId, currentLives, livesInFlight, maxLives, requestedLives,
                    purchasable);
            Integer reservedLives = summary.get().reservedLives();
            throw new LifeCapReachedException(capMessage(requestedLives, purchasable, maxLives, currentLives, reservedLives),
                    purchasable, MarketException.params("requestedLives", requestedLives,
                            "purchasableLives", purchasable, "maxLives", maxLives, "reservedLives", reservedLives));
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void validateCapacityPool(CourseCatalogOfferEntity offer) {
        if (offer != null && offer.getItemType() == ItemType.AI_CREDITS && offer.getCapacityPoolId() == null) {
            LOGGER.warn("AI_CREDITS offer {} has no capacity pool linked; rejecting purchase", offer.getId());
            throw new CatalogOfferInactiveException(
                    String.format("La oferta de créditos de IA con id '%s' no tiene cupo asignado.", offer.getId()),
                    MarketException.params("offerId", offer.getId()));
        }
    }

    /**
     * Builds the student-facing message: the US-142 life-cap text when no
     * life fits (explaining reserved lives when the student is at the cap and
     * some are reserved, issue #377), or how many still fit when the offer
     * grants more.
     *
     * @param requestedLives lives the offer grants
     * @param purchasable lives the student may still buy
     * @param maxLives effective maximum of the course
     * @param currentLives lives Accounting reports for the student
     * @param reservedLives lives held by attempts awaiting correction, may be null
     * @return the Spanish message
     */
    private String capMessage(int requestedLives, int purchasable, int maxLives, int currentLives,
                              Integer reservedLives) {
        if (purchasable == 0 && currentLives >= maxLives && reservedLives != null && reservedLives > 0) {
            int reserved = Math.min(reservedLives, currentLives);
            return String.format("Ya tenés el máximo de %d %s y %d %s por intentos que esperan la corrección del "
                    + "docente; al corregirlos, esas vidas se liberan o se descuentan. No se te cobró nada.",
                    maxLives, maxLives == 1 ? "vida" : "vidas", reserved,
                    reserved == 1 ? "está reservada" : "están reservadas");
        }
        if (purchasable == 0) {
            return orderRejectionMessageService.resolve(OrderRejectionReason.LIFE_CAP_REACHED).message();
        }
        return String.format("Esta oferta otorga %d vidas y solo podés sumar %d más sin superar el máximo de %d. "
                + "No se te cobró nada.", requestedLives, purchasable, maxLives);
    }
}
