package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import java.util.UUID;

/**
 * Service interface for managing course collective goals from the instructor
 * perspective (US-9465, Taiga #9499).
 *
 * <p>Supports creating collective goals in draft or immediately published state
 * (D22), publishing drafts, logically discarding drafts, and updating goals
 * subject to student-protection invariants (D12).</p>
 */
public interface GoalManageService {

    /**
     * Creates a new collective goal for a course cohort (D2, D22).
     *
     * <p>Validates parameters against {@code GoalRules} and resolves the
     * reward item snapshot if applicable (D27, D28). The goal is created
     * in {@code DRAFT} or directly in {@code OPEN} if {@code dto.publish()}
     * is {@code true}.</p>
     *
     * @param organizationId organization of the caller; the goal belongs to it
     * @param courseId course cohort identifier
     * @param professorId requesting professor user identifier
     * @param dto validated creation request payload
     * @return representation of the created collective goal
     */
    GoalResponseDto create(UUID organizationId, String courseId, String professorId, GoalCreateRequestDto dto);

    /**
     * Publishes a draft goal to {@code OPEN} status, setting
     * {@code publishedAt} to current time and revalidating {@code closesAt}
     * (D22, D23).
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @return representation of the published collective goal
     */
    GoalResponseDto publish(UUID organizationId, String courseId, Long goalId);

    /**
     * Logically discards a goal in {@code DRAFT} status (D12).
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     */
    void discard(UUID organizationId, String courseId, Long goalId);

    /**
     * Partially updates a collective goal (PATCH).
     *
     * <p>If the goal is in {@code DRAFT} or {@code OPEN} with zero committed
     * coins, all fields can be updated with full re-validation. If the goal
     * is {@code OPEN} and has contributions ({@code committed_amount > 0}),
     * updates are strictly constrained to favor students (D12): title and
     * description are free, target amount can only decrease (>= committed),
     * min contribution can only decrease, max per student can only increase,
     * on failure can only transition from FORFEIT to REFUND, and closes_at
     * extension is blocked until D20.</p>
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @param dto partial update request payload
     * @return representation of the updated collective goal
     */
    GoalResponseDto update(UUID organizationId, String courseId, Long goalId, GoalUpdateRequestDto dto);

    /**
     * Cancels an open collective goal (D11, US-9475 / Task #9544).
     *
     * <p>Transitions the goal from {@code OPEN} to {@code CANCELLED},
     * releases all held contributions with {@code COLLECTIVE_CANCELLED}
     * regardless of the failure policy (D11), and triggers the
     * cancellation notification hook.</p>
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId unique goal identifier
     * @return representation of the cancelled collective goal
     */
    GoalResponseDto cancel(UUID organizationId, String courseId, Long goalId);
}
