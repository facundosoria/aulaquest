package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/** Insert-only derived index of canonical items, for future run-result ownership and DB range checks. */
@Entity
@Table(name = "grading_plan_items", uniqueConstraints =
        @UniqueConstraint(name = "uq_grading_plan_item", columnNames = {"plan_version_id", "item_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanItemEntity {
    /** Storage identity, not the logical criterion key. */
    @Id @Column(name = "id", updatable = false) private UUID id;
    /** Exact immutable plan owner. */
    @Column(name = "plan_version_id", nullable = false, updatable = false) private UUID planVersionId;
    /** Logical key, unique within its plan. */
    @Column(name = "item_id", nullable = false, updatable = false, length = GradingPlanLimits.ITEM_ID_LENGTH) private String itemId;
    /** Exclusive source. */
    @Column(nullable = false, updatable = false, length = GradingPlanLimits.ITEM_STATE_LENGTH) private String source;
    /** Global percentage. */
    @Column(nullable = false, updatable = false, precision = GradingPlanLimits.PERCENTAGE_PRECISION, scale = 2)
    private BigDecimal weight;
    /** Execution order, not a gate. */
    @Column(nullable = false, updatable = false) private int priority;
    /** Optional accepted-score minimum. */
    @Column(updatable = false, precision = GradingPlanLimits.PERCENTAGE_PRECISION, scale = 2) private BigDecimal minimum;

    /**
     * Copies an existing item of another immutable version, such as a pool variant's clone of its base plan.
     * @param owner the immutable version that receives the copy
     * @param item the stored item to copy
     */
    public GradingPlanItemEntity(UUID owner, GradingPlanItemEntity item) {
        id = UUID.randomUUID();
        planVersionId = owner;
        itemId = item.itemId;
        source = item.source;
        weight = item.weight;
        priority = item.priority;
        minimum = item.minimum;
    }

    /**
     * Derives the index exclusively from validated canonical content.
     * @param owner immutable version
     * @param item normalized canonical item
     */
    public GradingPlanItemEntity(UUID owner, GradingPlan.Item item) {
        id = UUID.randomUUID();
        planVersionId = owner;
        itemId = item.itemId();
        source = item.source().name();
        weight = item.weight();
        priority = item.priority();
        minimum = item.minimum();
    }
}
