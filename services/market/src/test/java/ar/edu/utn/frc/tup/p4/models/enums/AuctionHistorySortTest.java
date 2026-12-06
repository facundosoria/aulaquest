package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AuctionHistorySort: wire mapping and aliases")
class AuctionHistorySortTest {

    @Test
    void wire_should_returnLowerSnakeCaseName() {
        assertThat(AuctionHistorySort.FINISHED_DESC.wire()).isEqualTo("finished_desc");
        assertThat(AuctionHistorySort.UPDATED_DESC.wire()).isEqualTo("updated_desc");
        assertThat(AuctionHistorySort.CREATED_DESC.wire()).isEqualTo("created_desc");
    }

    @Test
    void fromWire_should_resolveEnum_byExactWireName() {
        assertThat(AuctionHistorySort.fromWire("finished_desc")).contains(AuctionHistorySort.FINISHED_DESC);
        assertThat(AuctionHistorySort.fromWire("updated_desc")).contains(AuctionHistorySort.UPDATED_DESC);
        assertThat(AuctionHistorySort.fromWire("created_desc")).contains(AuctionHistorySort.CREATED_DESC);
    }

    @Test
    void fromWire_should_resolveEndedDescAlias() {
        assertThat(AuctionHistorySort.fromWire("ended_desc")).contains(AuctionHistorySort.FINISHED_DESC);
    }

    @ParameterizedTest
    @ValueSource(strings = {"schedule", "SCHEDULE", "finished", "finished_asc", "unknown", ""})
    void fromWire_should_returnEmpty_forUnknownValues(String value) {
        assertThat(AuctionHistorySort.fromWire(value)).isEmpty();
    }

    @Test
    void fromWire_should_returnEmpty_forNull() {
        assertThat(AuctionHistorySort.fromWire(null)).isEmpty();
    }
}
