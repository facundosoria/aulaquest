package ar.edu.utn.frc.tup.p4.entities;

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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Prize of a chest (US-12002, DEC-032).
 *
 * <p>An {@link ChestRewardKind#ITEM} prize keeps a frozen copy of the source
 * offer configuration in {@link #itemSnapshot}, plus the offer price at copy
 * time in {@link #itemValue}. A {@link ChestRewardKind#COINS} prize has no
 * source offer nor copy: it keeps its amount in {@link #coinAmount} and also
 * in {@link #itemValue}, so the suggested rarity and the warnings treat it as
 * an offer of that price (DEC-031). A {@link ChestRewardKind#XP} prize has no
 * source offer, copy nor value in coins: it keeps its amount in
 * {@link #xpAmount}, its {@link #itemValue} stays {@code null} and its rarity
 * is always the professor's (DEC-031). Editing, repricing or deleting the offer
 * does not change the prize, and saving it does not touch the offer stock.
 * The chest is referenced by {@link #chestId} without a JPA association. The
 * chest version does not change when only its prizes change: the management
 * service (Task #12009) must force its increment so concurrent edits of the
 * prize list are detected.</p>
 */
@Entity
@Table(name = "chest_rewards", indexes = @Index(name = "idx_chest_reward_chest",
        columnList = "chest_id, deleted, position"))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChestRewardEntity {

    /**
     * Internal primary key.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the owning chest, copied from it. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Identifier of the owning chest.
     */
    @Column(name = "chest_id", nullable = false)
    private Long chestId;

    /**
     * Kind of prize: {@link ChestRewardKind#ITEM}, {@link ChestRewardKind#COINS}
     * or {@link ChestRewardKind#XP}.
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "reward_kind", nullable = false, length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ChestRewardKind rewardKind = ChestRewardKind.ITEM;

    /**
     * Rarity chosen by the professor.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "rarity", nullable = false, length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private ChestRarity rarity;

    /**
     * Display order within the chest, starting at zero.
     */
    @Column(name = "position", nullable = false)
    private Integer position;

    /**
     * Source offer identity, kept as provenance only.
     */
    @Column(name = "source_offer_id")
    private Long sourceOfferId;

    /**
     * Source offer price in coins at copy time, or the amount of a coins
     * prize; {@code null} for an XP prize, which has no value in coins.
     */
    @Column(name = "item_value")
    private Integer itemValue;

    /**
     * Frozen copy of the source offer configuration; {@code null} for a coins
     * or XP prize.
     */
    @Embedded
    private AuctionItemSnapshot itemSnapshot;

    /**
     * Coins a {@link ChestRewardKind#COINS} prize gives; {@code null} for an item.
     */
    @Column(name = "coin_amount")
    private Integer coinAmount;

    /**
     * XP a {@link ChestRewardKind#XP} prize gives; {@code null} for the other kinds.
     */
    @Column(name = "xp_amount")
    private Integer xpAmount;

    /**
     * Logical delete flag; a removed prize stays for the orders that drew it.
     */
    @Builder.Default
    @Column(name = "deleted", nullable = false)
    private Boolean deleted = Boolean.FALSE;

    /**
     * Insertion timestamp, immutable after persistence.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Last update timestamp.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Fills the defaults left empty by setters and initializes the audit
     * timestamps.
     */
    @PrePersist
    protected void beforeInsert() {
        if (rewardKind == null) {
            rewardKind = ChestRewardKind.ITEM;
        }
        if (deleted == null) {
            deleted = Boolean.FALSE;
        }
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    /**
     * Refreshes the update timestamp.
     */
    @PreUpdate
    protected void beforeUpdate() {
        updatedAt = LocalDateTime.now();
    }

    /**
     * Quantity of AI credits granted by this prize item snapshot, if any.
     *
     * @return AI credits quantity or null
     */
    public Integer getCreditsQuantity() {
        return itemSnapshot != null ? itemSnapshot.getCreditsQuantity() : null;
    }

    /**
     * Tells whether this prize gives coins.
     *
     * @return {@code true} for a {@link ChestRewardKind#COINS} prize
     */
    public boolean isCoins() {
        return rewardKind == ChestRewardKind.COINS;
    }

    /**
     * Tells whether this prize gives XP.
     *
     * @return {@code true} for a {@link ChestRewardKind#XP} prize
     */
    public boolean isXp() {
        return rewardKind == ChestRewardKind.XP;
    }
}
