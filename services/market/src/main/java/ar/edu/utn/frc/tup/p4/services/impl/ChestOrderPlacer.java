package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ConcurrentPurchaseKeyException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates a chest order inside the purchase transaction (US-12004 T04 /
 * Task #12019): locks the chest row, checks it, checks the limit, draws the
 * prize and saves the order with its draw, so a chest order never exists
 * without its prize (DEC-032). Every rejection happens before the draw.
 * Must run inside a transaction: the lock lives until it ends.
 */
@Component
@RequiredArgsConstructor
public class ChestOrderPlacer {

    /**
     * Logger of created chest orders.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChestOrderPlacer.class);

    /**
     * Message of a chest with an XP prize bought with a course or a student
     * that is not a UUID.
     */
    static final String MSG_XP_IDS_NOT_UUID =
            "Para comprar un cofre con premios de XP, el curso y el alumno deben tener un identificador UUID.";

    /**
     * Chests, read with the row lock.
     */
    private final ChestRepository chestRepository;

    /**
     * Prizes of the chest, in draw order.
     */
    private final ChestRewardRepository rewardRepository;

    /**
     * Orders: the key re-check and the save.
     */
    private final OrderRepository orderRepository;

    /**
     * Stored draw of each chest order.
     */
    private final ChestOrderDrawRepository drawRepository;

    /**
     * Per-student limit (US-12004 T03), counted under the chest lock.
     */
    private final ChestPurchaseLimitGuard limitGuard;

    /**
     * The draw (US-12004 T02).
     */
    private final ChestDrawer drawer;

    /**
     * Rejects a chest with a TTL boost prize while its flag is off.
     */
    private final TtlBoostPolicy ttlBoostPolicy;

    /**
     * Rejects a chest with a coins prize while its flag is off.
     */
    private final ChestCoinPrizePolicy coinPrizePolicy;

    /**
     * Rejects a chest with an XP prize while its flag is off.
     */
    private final ChestXpPrizePolicy xpPrizePolicy;

    /**
     * Places the chest order.
     *
     * @param organizationId organization of the buyer
     * @param courseId course cohort identifier
     * @param studentId the already-trimmed buyer
     * @param chestId the chest to buy
     * @param idempotencyKey the purchase key
     * @param fingerprint the purchase content fingerprint
     * @return the saved order
     * @throws InvalidRequestException when an id is too long for Accounting,
     *         the chest has an XP prize and the course or the student is
     *         not a UUID, or the chest has a coins or XP prize whose flag is off
     * @throws ChestNotFoundException when the chest is missing, is not
     *         published or has nothing to draw
     * @throws ConcurrentPurchaseKeyException when a concurrent purchase
     *         already used the key
     */
    public OrderEntity place(UUID organizationId, String courseId, String studentId, Long chestId,
                             String idempotencyKey, String fingerprint) {
        requireExternalIds(courseId, studentId);
        ChestEntity chest = chestRepository.findForUpdate(organizationId, chestId, courseId)
                .filter(found -> found.getStatus() == ChestStatus.PUBLISHED)
                .orElseThrow(() -> new ChestNotFoundException(chestId, courseId));
        if (orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(organizationId, idempotencyKey,
                studentId).isPresent()) {
            throw new ConcurrentPurchaseKeyException(idempotencyKey);
        }
        List<ChestRewardEntity> prizes = rewardRepository
                .findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(organizationId, chestId);
        ttlBoostPolicy.requireChestPurchasable(chestId, prizes);
        requireAmountPrizesEnabled(prizes);
        requireUuidsForXp(prizes, courseId, studentId);
        limitGuard.check(chest, studentId);
        ChestDrawResult result = draw(chest, prizes, courseId)
                .orElseThrow(() -> new ChestNotFoundException(chestId, courseId));

        OrderEntity saved = orderRepository.save(order(chest, result.prize(), courseId, studentId,
                idempotencyKey, fingerprint));
        drawRepository.save(ChestOrderDrawEntity.of(saved.getId(), chest, result));
        LOGGER.info("Chest order created: orderId={}, chestId={}, rarity={}, rewardId={}",
                saved.getId(), chestId, result.rarity(), result.prize().getId());
        return saved;
    }

    /**
     * Rejects (400) ids longer than Accounting's 36 characters, as a direct
     * purchase does, before locking anything.
     *
     * @param courseId course cohort identifier
     * @param studentId the buyer
     */
    private static void requireExternalIds(String courseId, String studentId) {
        if (!ExternalId.fits(courseId) || !ExternalId.fits(studentId)) {
            throw new InvalidRequestException(ExternalId.fits(courseId) ? "studentId" : "courseId", String.format(
                    "El identificador del curso y el del alumno deben tener como máximo %d caracteres.",
                    ExternalId.MAX_LENGTH), MarketErrorCode.VALIDATION_TOO_LONG,
                    MarketException.params("max", ExternalId.MAX_LENGTH));
        }
    }

    /**
     * Rejects (400) the purchase of a chest with a coins or XP prize while
     * its flag is off: a chest configured while the flag was on would charge
     * the student and the credit would reach no consumer. It looks at every
     * prize, not at the drawn one, so the answer never depends on luck.
     *
     * @param prizes the chest's non-deleted prizes
     */
    private void requireAmountPrizesEnabled(List<ChestRewardEntity> prizes) {
        boolean coinsBlocked = !coinPrizePolicy.allowsCoinPrizes()
                && prizes.stream().anyMatch(prize -> prize.getRewardKind() == ChestRewardKind.COINS);
        if (coinsBlocked) {
            throw new InvalidRequestException("rewardKind", ChestPrizeResolver.MSG_COINS_UNAVAILABLE,
                    MarketErrorCode.VALIDATION_INVALID_VALUE, null);
        }
        if (!xpPrizePolicy.allowsXpPrizes() && prizes.stream().anyMatch(ChestRewardEntity::isXp)) {
            throw new InvalidRequestException("rewardKind", ChestPrizeResolver.MSG_XP_UNAVAILABLE,
                    MarketErrorCode.VALIDATION_INVALID_VALUE, null);
        }
    }

    /**
     * Rejects (400) the purchase of a chest with an XP prize when the course
     * or the student is not a canonical UUID (DEC-033): Roadmap parses both as
     * UUIDs and sends anything else to its DLT, which would leave the chest
     * charged without its XP. It looks at every prize, not at the drawn one,
     * so it runs before the draw and its outcome never depends on it.
     *
     * @param prizes the chest's non-deleted prizes
     * @param courseId course cohort identifier
     * @param studentId the buyer
     */
    private static void requireUuidsForXp(List<ChestRewardEntity> prizes, String courseId, String studentId) {
        if (prizes.stream().noneMatch(ChestRewardEntity::isXp)) {
            return;
        }
        boolean courseOk = ExternalId.isUuid(courseId);
        if (!courseOk || !ExternalId.isUuid(studentId)) {
            throw new InvalidRequestException(courseOk ? "studentId" : "courseId",
                    MSG_XP_IDS_NOT_UUID, MarketErrorCode.VALIDATION_INVALID_FORMAT, null);
        }
    }

    /**
     * Draws the prize. A chest with nothing to draw gives no result, so the
     * purchase answers 404, like its detail for the student.
     *
     * @param chest the locked chest
     * @param prizes its non-deleted prizes
     * @param courseId course cohort identifier
     * @return the draw result, or empty when there is nothing to draw
     */
    private Optional<ChestDrawResult> draw(ChestEntity chest, List<ChestRewardEntity> prizes, String courseId) {
        try {
            return Optional.of(drawer.draw(chest, prizes));
        } catch (ChestInvalidParametersException ex) {
            LOGGER.warn("Published chest {} of course {} cannot be drawn; purchase rejected", chest.getId(), courseId);
            return Optional.empty();
        }
    }

    /**
     * Builds the chest order: no offer, stock reservation or icon of its own;
     * the item type and quantity of the drawn prize and the chest price. A
     * coins or XP prize leaves the item type empty and the quantity at 1,
     * which {@link OrderEntity#isChestPostChargePrize()} reads (DEC-033,
     * DEC-034).
     *
     * @param chest the chest bought
     * @param prize the drawn prize
     * @param courseId course cohort identifier
     * @param studentId the buyer
     * @param idempotencyKey the purchase key
     * @param fingerprint the purchase content fingerprint
     * @return the order, not saved yet
     */
    private static OrderEntity order(ChestEntity chest, ChestRewardEntity prize, String courseId, String studentId,
                                     String idempotencyKey, String fingerprint) {
        AuctionItemSnapshot copy = prize.getRewardKind() == ChestRewardKind.ITEM ? prize.getItemSnapshot() : null;
        ItemType itemType = copy == null ? null : copy.getItemType();
        return OrderEntity.builder()
                .organizationId(chest.getOrganizationId())
                .orderRef(UUID.randomUUID())
                .courseId(courseId)
                .studentId(studentId)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .itemType(itemType)
                .offerName(chest.getName())
                .quantity(itemType == ItemType.LIFE ? lives(copy) : 1)
                .appliedPrice(OrderEntity.normalizePrice(BigDecimal.valueOf(chest.getCoinPrice())))
                .status(OrderStatus.CREATED)
                .idempotencyKey(idempotencyKey)
                .requestFingerprint(fingerprint)
                .deleted(false)
                .build();
    }

    /**
     * Lives a life prize grants. A missing or non-positive value counts as one
     * life, as for a life offer.
     *
     * @param copy configuration of the life prize
     * @return the lives granted, at least 1
     */
    private static int lives(AuctionItemSnapshot copy) {
        Integer livesGranted = copy.getLivesGranted();
        return livesGranted == null || livesGranted < 1 ? 1 : livesGranted;
    }
}
