package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit test for {@link SagaRouting} (US-9472 T03, outbox-routing spec): an
 * order routing keeps the {@code ORDER} aggregate without a key, a goal
 * contribution routing is keyed by its goal ({@code course_id:order_id},
 * DEC-029), an auction bid routing is keyed by the bidder's account
 * ({@code student_id:course_id}, DEC-038), and a non-order routing never goes
 * without a key.
 */
class SagaRoutingTest {

    private static final Long ORDER_ID = 42L;
    private static final Long CONTRIBUTION_ID = 7L;
    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String GOAL_ORDER_ID = "5f0c2a3e-8a7b-4c1d-9e2f-1a2b3c4d5e6f";
    private static final Long BID_ID = 11L;

    @Test
    @DisplayName("An order routing keeps the ORDER aggregate, the order id and no message key")
    void orderRouting_shouldKeepOrderAggregateWithoutKey() {
        SagaRouting routing = new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_ORDER);
        assertThat(routing.aggregateId()).isEqualTo(ORDER_ID);
        assertThat(routing.studentId()).isEqualTo(STUDENT_ID);
        assertThat(routing.messageKey()).isNull();
    }

    @Test
    @DisplayName("An order routing without a student id is still valid (order event publisher)")
    void orderRouting_shouldAcceptMissingStudentId() {
        SagaRouting routing = new SagaRouting(ORDER_ID, null, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_ORDER);
        assertThat(routing.messageKey()).isNull();
    }

    @Test
    @DisplayName("A goal contribution routing uses the GOAL_CONTRIBUTION aggregate keyed by course_id:order_id")
    void goalContribution_shouldBeKeyedByGoal() {
        SagaRouting routing = SagaRouting.goalContribution(CONTRIBUTION_ID, STUDENT_ID, COURSE_ID, GOAL_ORDER_ID, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(routing.aggregateId()).isEqualTo(CONTRIBUTION_ID);
        assertThat(routing.studentId()).isEqualTo(STUDENT_ID);
        assertThat(routing.messageKey()).isEqualTo(COURSE_ID + ":" + GOAL_ORDER_ID);
    }

    @Test
    @DisplayName("Two students of the same goal share the key; another goal of the course does not")
    void goalContribution_shouldShareTheKeyOnlyWithinOneGoal() {
        String key = SagaRouting.goalContribution(1L, "s1", COURSE_ID, GOAL_ORDER_ID, TestOrganizations.ORG_A).messageKey();

        assertThat(SagaRouting.goalContribution(2L, "s2", COURSE_ID, GOAL_ORDER_ID, TestOrganizations.ORG_A).messageKey()).isEqualTo(key);
        assertThat(SagaRouting.goalContribution(3L, "s1", COURSE_ID, "other-goal", TestOrganizations.ORG_A).messageKey()).isNotEqualTo(key);
    }

    @Test
    @DisplayName("A goal routing uses the GOAL aggregate, null studentId, and is keyed by course_id:order_id")
    void goal_shouldBeKeyedByGoal() {
        SagaRouting routing = SagaRouting.goal(10L, COURSE_ID, GOAL_ORDER_ID, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(routing.aggregateId()).isEqualTo(10L);
        assertThat(routing.studentId()).isNull();
        assertThat(routing.messageKey()).isEqualTo(COURSE_ID + ":" + GOAL_ORDER_ID);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("A non-order routing without a non-blank message key is rejected")
    void nonOrderRouting_shouldRejectMissingKey(String messageKey) {
        assertThatThrownBy(() -> new SagaRouting(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, CONTRIBUTION_ID,
                STUDENT_ID, messageKey, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("messageKey");
    }

    @Test
    @DisplayName("A goal contribution routing without a course or a goal order id is rejected")
    void goalContribution_shouldRejectMissingKeyParts() {
        assertThatThrownBy(() -> SagaRouting.goalContribution(CONTRIBUTION_ID, STUDENT_ID, null, GOAL_ORDER_ID, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SagaRouting.goalContribution(CONTRIBUTION_ID, STUDENT_ID, COURSE_ID, " ", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A routing without an aggregate type is rejected")
    void routing_shouldRejectMissingAggregateType() {
        assertThatThrownBy(() -> new SagaRouting(null, ORDER_ID, STUDENT_ID, null, TestOrganizations.ORG_A))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("aggregateType");
    }

    @Test
    @DisplayName("A goal routing is a GOAL row keyed course_id:order_id, without a student (US-9474 T01)")
    void goal_shouldRouteTheGoalAggregateByItsCollectiveKey() {
        SagaRouting routing = SagaRouting.goal(ORDER_ID, COURSE_ID, GOAL_ORDER_ID, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(routing.aggregateId()).isEqualTo(ORDER_ID);
        assertThat(routing.studentId()).isNull();
        assertThat(routing.messageKey()).isEqualTo(
                SagaRouting.goalContribution(CONTRIBUTION_ID, STUDENT_ID, COURSE_ID, GOAL_ORDER_ID, TestOrganizations.ORG_A).messageKey());
    }

    @Test
    @DisplayName("A goal item routing is a GOAL_CONTRIBUTION row keyed by the contributor (US-9474 T03)")
    void goalItem_shouldRouteTheContributionByItsStudent() {
        SagaRouting routing = SagaRouting.goalItem(CONTRIBUTION_ID, STUDENT_ID, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(routing.aggregateId()).isEqualTo(CONTRIBUTION_ID);
        assertThat(routing.studentId()).isEqualTo(STUDENT_ID);
        assertThat(routing.messageKey()).isEqualTo(STUDENT_ID);
    }

    @Test
    @DisplayName("An auction item routing is an AUCTION_BID row keyed by the winner (US-8397 Task-8418)")
    void auctionItem_shouldRouteTheWinnerBidByItsStudent() {
        SagaRouting routing = SagaRouting.auctionItem(BID_ID, STUDENT_ID, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_AUCTION_BID);
        assertThat(routing.aggregateId()).isEqualTo(BID_ID);
        assertThat(routing.studentId()).isEqualTo(STUDENT_ID);
        assertThat(routing.messageKey()).isEqualTo(STUDENT_ID);
    }

    @Test
    @DisplayName("An auction bid routing is an AUCTION_BID row keyed student_id:course_id (US-11436 T02, DEC-038)")
    void auctionBid_shouldBeKeyedByTheBiddersAccount() {
        SagaRouting routing = SagaRouting.auctionBid(BID_ID, STUDENT_ID, COURSE_ID, TestOrganizations.ORG_A);

        assertThat(routing.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_AUCTION_BID);
        assertThat(routing.aggregateId()).isEqualTo(BID_ID);
        assertThat(routing.studentId()).isEqualTo(STUDENT_ID);
        assertThat(routing.messageKey()).isEqualTo(STUDENT_ID + ":" + COURSE_ID);
    }

    @Test
    @DisplayName("Two bids of one bidder in the course share the key; another bidder or course does not")
    void auctionBid_shouldShareTheKeyOnlyWithinOneAccount() {
        String key = SagaRouting.auctionBid(1L, "s1", COURSE_ID, TestOrganizations.ORG_A).messageKey();

        assertThat(SagaRouting.auctionBid(2L, "s1", COURSE_ID, TestOrganizations.ORG_A).messageKey()).isEqualTo(key);
        assertThat(SagaRouting.auctionBid(3L, "s2", COURSE_ID, TestOrganizations.ORG_A).messageKey()).isNotEqualTo(key);
        assertThat(SagaRouting.auctionBid(4L, "s1", "COURSE_OTHER", TestOrganizations.ORG_A).messageKey()).isNotEqualTo(key);
    }

    @Test
    @DisplayName("The bid key is the account key, not the goal key (DEC-038 discards course_id:order_id)")
    void auctionBid_shouldNotUseTheCollectiveKey() {
        assertThat(SagaRouting.auctionBid(BID_ID, STUDENT_ID, COURSE_ID, TestOrganizations.ORG_A).messageKey())
                .isEqualTo(SagaRouting.accountKey(STUDENT_ID, COURSE_ID))
                .isNotEqualTo(SagaRouting.collectiveKey(COURSE_ID, GOAL_ORDER_ID));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("An auction bid routing without a student or a course is rejected")
    void auctionBid_shouldRejectMissingKeyParts(String blank) {
        assertThatThrownBy(() -> SagaRouting.auctionBid(BID_ID, blank, COURSE_ID, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("studentId");
        assertThatThrownBy(() -> SagaRouting.auctionBid(BID_ID, STUDENT_ID, blank, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("courseId");
    }

    @Test
    @DisplayName("An auction bid routing with a part longer than Accounting's limit is rejected")
    void auctionBid_shouldRejectKeyPartsLongerThanAccountingLimit() {
        String tooLong = "s".repeat(ExternalId.MAX_LENGTH + 1);
        String longest = "s".repeat(ExternalId.MAX_LENGTH);

        assertThatThrownBy(() -> SagaRouting.auctionBid(BID_ID, tooLong, COURSE_ID, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("studentId");
        assertThatThrownBy(() -> SagaRouting.auctionBid(BID_ID, STUDENT_ID, tooLong, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("courseId");
        assertThat(SagaRouting.accountKey(longest, longest).length())
                .isLessThanOrEqualTo(OutboxEventEntity.MESSAGE_KEY_LENGTH);
    }
}
