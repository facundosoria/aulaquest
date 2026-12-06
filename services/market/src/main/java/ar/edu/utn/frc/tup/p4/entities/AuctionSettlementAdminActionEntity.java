package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Audit row of an administrator's decision on a failed auction settlement (US
 * #8397, Task #8419; decision D2.4): who took it, what it was, the auction
 * state before and after and how many steps it touched. It is written in the
 * transaction that applies the decision, so there is no change without its
 * record. A cancellation row also marks the auction as cancelling: the loser
 * release machinery reads it to release every hold as cancelled.
 */
@Entity
@Table(name = "auction_settlement_admin_actions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionSettlementAdminActionEntity {

    /** Length of the enum columns. */
    private static final int ENUM_LENGTH = 30;

    /** Length of the actor identifier. */
    private static final int ACTOR_LENGTH = 100;

    /** Own identity. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Organization of the auction; the decision is read and written only inside it. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Auction the decision was taken on. */
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /** Decision taken. */
    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = ENUM_LENGTH)
    private AuctionSettlementAdminActionType action;

    /** Gateway identity of the administrator. */
    @Column(name = "actor_id", nullable = false, updatable = false, length = ACTOR_LENGTH)
    private String actorId;

    /** Auction state when the decision was taken. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status_before", nullable = false, updatable = false, length = ENUM_LENGTH)
    private AuctionStatus statusBefore;

    /** Auction state right after the decision. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status_after", nullable = false, updatable = false, length = ENUM_LENGTH)
    private AuctionStatus statusAfter;

    /** Steps the decision renewed, failed or registered. */
    @Column(name = "affected_steps", nullable = false, updatable = false)
    private int affectedSteps;

    /** Moment of the decision, in the application clock. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Status transition recorded by an administrative decision.
     *
     * @param before state of the auction before the decision
     * @param after state of the auction after the decision
     */
    public record StatusChange(AuctionStatus before, AuctionStatus after) {
    }

    /**
     * Records a decision.
     * @param organizationId organization of the auction
     * @param auctionId auction the decision was taken on
     * @param action decision taken
     * @param actorId gateway identity of the administrator
     * @param statusChange auction state before and after the decision
     * @param affectedSteps steps it touched
     * @param now moment of the decision
     * @return the audit row, not persisted yet
     * @throws IllegalArgumentException when a required value is missing
     */
    public static AuctionSettlementAdminActionEntity of(UUID organizationId, UUID auctionId,
            AuctionSettlementAdminActionType action, String actorId, StatusChange statusChange,
            int affectedSteps, LocalDateTime now) {
        if (organizationId == null || auctionId == null || action == null || actorId == null || actorId.isBlank()
                || statusChange == null || statusChange.before() == null || statusChange.after() == null
                || now == null || affectedSteps < 0) {
            throw new IllegalArgumentException("An administrator action requires all its values");
        }
        AuctionSettlementAdminActionEntity row = new AuctionSettlementAdminActionEntity();
        row.organizationId = organizationId;
        row.auctionId = auctionId;
        row.action = action;
        row.actorId = actorId.length() > ACTOR_LENGTH ? actorId.substring(0, ACTOR_LENGTH) : actorId;
        row.statusBefore = statusChange.before();
        row.statusAfter = statusChange.after();
        row.affectedSteps = affectedSteps;
        row.createdAt = now;
        return row;
    }
}
