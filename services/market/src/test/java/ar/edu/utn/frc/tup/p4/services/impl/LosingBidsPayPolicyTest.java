package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LosingBidsPayPolicyTest {

    @Test
    void requireAvailable_should_rejectLosingBidsPay_when_theFlagIsOff() {
        LosingBidsPayPolicy policy = new LosingBidsPayPolicy(false);

        assertThatThrownBy(() -> policy.requireAvailable(true))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(error -> {
                    InvalidRequestException invalid = (InvalidRequestException) error;
                    assertThat(invalid.getField()).isEqualTo("losing_bids_pay");
                    assertThat(invalid.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
                });
    }

    @Test
    void requireAvailable_should_acceptAnAuctionThatReleasesItsLosers_when_theFlagIsOff() {
        LosingBidsPayPolicy policy = new LosingBidsPayPolicy(false);

        assertThatCode(() -> policy.requireAvailable(false)).doesNotThrowAnyException();
    }

    @Test
    void requireAvailable_should_acceptLosingBidsPay_when_theFlagIsOn() {
        LosingBidsPayPolicy policy = new LosingBidsPayPolicy(true);

        assertThatCode(() -> policy.requireAvailable(true)).doesNotThrowAnyException();
    }
}
