package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ChestCoinPrizeName;
import ar.edu.utn.frc.tup.p4.models.ChestXpPrizeName;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Result of the random prize draw performed when a student purchases a chest
 * (US-12004 T01, Task #12016; DEC-032).
 *
 * <p>Persists the drawn prize with its rarity and a completely independent,
 * frozen copy of the item delivery configuration in {@link #itemSnapshot}, or
 * the amount in {@link #coinAmount} for a coins prize (DEC-034) or in
 * {@link #xpAmount} for an XP prize (DEC-033).
 * Retries, reconciliations and duplicate events read this result without
 * ever drawing again.</p>
 *
 * <p>Immutable once saved (US-12004 T05, Task #12020): no setters, and
 * Hibernate never writes an update for it, so no saga step can change the
 * prize a student drew. A change made to a loaded draw is ignored without
 * an error; fixing a stored draw by hand takes SQL.</p>
 */
@Entity
@Table(name = "chest_order_draws",
        uniqueConstraints = @UniqueConstraint(name = "uk_chest_order_draw_order", columnNames = "order_id"),
        indexes = @Index(name = "idx_chest_order_draw_chest", columnList = "chest_id"))
@Immutable
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChestOrderDrawEntity {

    /**
     * Internal primary key.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the order; the draw is read and written only inside it.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Identifier of the purchase order that drew this prize. 1:1 association.
     */
    @Column(name = "order_id", nullable = false)
    private Long orderId;

    /**
     * Identifier of the purchased chest.
     */
    @Column(name = "chest_id", nullable = false)
    private Long chestId;

    /**
     * Identifier of the drawn prize row in {@code chest_rewards}.
     */
    @Column(name = "reward_id", nullable = false)
    private Long rewardId;

    /**
     * Snapshot of the chest name at draw time.
     */
    @Column(name = "chest_name", nullable = false, length = CourseCatalogOfferEntity.NAME_LENGTH)
    private String chestName;

    /**
     * Snapshot of the drawn item prize name at draw time.
     */
    @Column(name = "reward_name", nullable = false, length = CourseCatalogOfferEntity.NAME_LENGTH)
    private String rewardName;

    /**
     * Rarity tier drawn according to the chest weights.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "rarity", nullable = false, length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ChestRarity rarity;

    /**
     * Coin price snapshot of the source offer at copy time, kept for audit;
     * {@code null} for an XP prize.
     */
    @Column(name = "item_value")
    private Integer itemValue;

    /**
     * Frozen delivery configuration snapshot copied from the drawn prize;
     * {@code null} for a coins or XP prize.
     */
    @Embedded
    private AuctionItemSnapshot itemSnapshot;

    /**
     * Kind of the drawn prize; {@link ChestRewardKind#ITEM} for the draws
     * stored before coins prizes existed.
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "reward_kind", nullable = false, length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ChestRewardKind rewardKind = ChestRewardKind.ITEM;

    /**
     * Coins the drawn prize gives; {@code null} for an item.
     */
    @Column(name = "coin_amount")
    private Integer coinAmount;

    /**
     * XP the drawn prize gives; {@code null} for the other kinds.
     */
    @Column(name = "xp_amount")
    private Integer xpAmount;

    /**
     * Insertion timestamp, immutable once persisted.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Same as {@link #createdAt}: a draw is never updated. Kept for the
     * schema of V23.
     */
    @Column(name = "updated_at", nullable = false, updatable = false)
    private LocalDateTime updatedAt;

    /**
     * Builds the stored draw of a chest order (US-12004 T04): the chest, the
     * drawn prize and rarity, and a copy of the prize configuration that does
     * not share the prize's embedded instance. A coins or XP prize keeps its
     * amount and a name built from it instead of a copy.
     *
     * @param orderId identifier of the saved order
     * @param chest the chest bought
     * @param result the draw result
     * @return the draw, not saved yet
     */
    public static ChestOrderDrawEntity of(Long orderId, ChestEntity chest, ChestDrawResult result) {
        ChestRewardEntity prize = result.prize();
        ChestOrderDrawEntityBuilder draw = ChestOrderDrawEntity.builder()
                .organizationId(chest.getOrganizationId())
                .orderId(orderId)
                .chestId(chest.getId())
                .chestName(chest.getName())
                .rewardId(prize.getId())
                .rarity(result.rarity())
                .itemValue(prize.getItemValue())
                .rewardKind(prize.getRewardKind());
        if (prize.isCoins()) {
            return draw.rewardName(ChestCoinPrizeName.of(prize.getCoinAmount()))
                    .coinAmount(prize.getCoinAmount())
                    .build();
        }
        if (prize.isXp()) {
            return draw.rewardName(ChestXpPrizeName.of(prize.getXpAmount()))
                    .xpAmount(prize.getXpAmount())
                    .build();
        }
        AuctionItemSnapshot copy = prize.getItemSnapshot().toBuilder().build();
        return draw.rewardName(copy.getItemName()).itemSnapshot(copy).build();
    }

    /**
     * Quantity of AI credits granted by this drawn prize item snapshot, if any.
     *
     * @return AI credits quantity or null
     */
    public Integer getCreditsQuantity() {
        return itemSnapshot != null ? itemSnapshot.getCreditsQuantity() : null;
    }

    /**
     * Tells whether the drawn prize gives coins.
     *
     * @return {@code true} for a {@link ChestRewardKind#COINS} draw
     */
    public boolean isCoins() {
        return rewardKind == ChestRewardKind.COINS;
    }

    /**
     * Tells whether the drawn prize gives XP.
     *
     * @return {@code true} for a {@link ChestRewardKind#XP} draw
     */
    public boolean isXp() {
        return rewardKind == ChestRewardKind.XP;
    }

    /**
     * Lifecycle callback before insertion: sets audit timestamps.
     */
    @PrePersist
    protected void beforeInsert() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
    }
}
