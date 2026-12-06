package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Minimal auction bid model of US #11436 T01 (DEC-038). */
@DisplayName("Auction bid placement values")
class AuctionBidEntityTest {

    private static final UUID AUCTION_ID = UUID.fromString("5f0c2a3e-8a7b-4c1d-9e2f-1a2b3c4d5e6f");

    @Test
    void place_should_startHoldRequested_withTheAuctionCourse() {
        AuctionBidEntity bid = AuctionBidEntity.place(auction(AUCTION_ID), "student-a", new BigDecimal("120.00"));

        assertThat(bid.getId()).isNull();
        assertThat(bid.getAuctionId()).isEqualTo(AUCTION_ID);
        assertThat(bid.getCourseId()).isEqualTo("cohort-a");
        assertThat(bid.getStudentId()).isEqualTo("student-a");
        assertThat(bid.getAmount()).isEqualByComparingTo("120");
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        assertThat(bid.getHoldId()).isNull();
        assertThat(bid.getHoldExpiresAt()).isNull();
    }

    @Test
    void place_should_reject_when_auctionIsMissingOrUnsaved() {
        assertThatThrownBy(() -> AuctionBidEntity.place(null, "student-a", BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionBidEntity.place(auction(null), "student-a", BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void place_should_reject_when_studentIsBlank(String studentId) {
        assertThatThrownBy(() -> AuctionBidEntity.place(auction(AUCTION_ID), studentId, BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "0.00"})
    void place_should_reject_when_amountIsNotPositive(String amount) {
        assertThatThrownBy(() -> AuctionBidEntity.place(auction(AUCTION_ID), "student-a", new BigDecimal(amount)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void place_should_reject_when_amountIsMissing() {
        assertThatThrownBy(() -> AuctionBidEntity.place(auction(AUCTION_ID), "student-a", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"ACTIVE", "OUTBID"})
    void withdraw_should_moveAConfirmedBidToWithdrawn(AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction(AUCTION_ID), "student-a", new BigDecimal("120.00"));
        bid.setStatus(status);
        LocalDateTime withdrawnAt = LocalDateTime.of(2026, 10, 21, 12, 0);

        bid.withdraw(withdrawnAt);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(bid.getAmount()).isEqualByComparingTo("120");
        assertThat(bid.getWithdrawnAt()).isEqualTo(withdrawnAt);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"HOLD_REQUESTED", "WINNING", "RELEASED", "REJECTED",
            "WITHDRAWN"})
    void withdraw_should_reject_when_theBidIsNotWithdrawable(AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction(AUCTION_ID), "student-a", new BigDecimal("120.00"));
        bid.setStatus(status);

        assertThatThrownBy(() -> bid.withdraw(LocalDateTime.of(2026, 10, 21, 12, 0)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(bid.getStatus()).isEqualTo(status);
        assertThat(bid.getWithdrawnAt()).isNull();
    }

    private static AuctionEntity auction(UUID id) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        ReflectionTestUtils.setField(auction, "id", id);
        auction.setCourseId("cohort-a");
        auction.setCreatedBy("professor-a");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.OPEN);
        return auction;
    }
}
