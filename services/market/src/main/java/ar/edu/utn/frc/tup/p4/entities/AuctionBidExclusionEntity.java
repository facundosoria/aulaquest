package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** Persistent exclusion of one student from an auction. */
@Entity
@Table(name = "auction_bid_exclusions",
        uniqueConstraints = @UniqueConstraint(name = AuctionBidExclusionEntity.STUDENT_CONSTRAINT,
                columnNames = {"auction_id", "student_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionBidExclusionEntity {

    /** Unique student exclusion within an auction. */
    public static final String STUDENT_CONSTRAINT = "uk_auction_bid_exclusion_student";

    /** Persistence identity. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Organization of the exclusion: the one of its auction. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Auction that excludes the student. */
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /** Excluded student. */
    @Column(name = "student_id", nullable = false, updatable = false, length = OrderEntity.STUDENT_ID_LENGTH)
    private String studentId;

    /** Why the student may no longer bid. */
    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, updatable = false, length = OrderEntity.ENUM_LENGTH)
    private AuctionBidExclusionReason reason;

    /** Time the exclusion took effect. */
    @Column(name = "excluded_at", nullable = false, updatable = false)
    private LocalDateTime excludedAt;

    /**
     * Creates a student exclusion.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId excluded student
     * @param reason exclusion reason
     * @param excludedAt exclusion time
     * @return a new exclusion
     */
    public static AuctionBidExclusionEntity exclude(UUID organizationId, UUID auctionId, String studentId,
                                                     AuctionBidExclusionReason reason, LocalDateTime excludedAt) {
        if (organizationId == null || auctionId == null || studentId == null || studentId.isBlank()
                || reason == null || excludedAt == null) {
            throw new IllegalArgumentException("An auction bid exclusion requires every field");
        }
        AuctionBidExclusionEntity exclusion = new AuctionBidExclusionEntity();
        exclusion.organizationId = organizationId;
        exclusion.auctionId = auctionId;
        exclusion.studentId = studentId;
        exclusion.reason = reason;
        exclusion.excludedAt = excludedAt;
        return exclusion;
    }
}
