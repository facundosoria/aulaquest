package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Optimistic auction version carried in the body (US-8394 T02)")
class AuctionVersionGuardTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @Test
    void requireVersion_should_readTheBodyVersion() {
        assertThat(AuctionVersionGuard.requireVersion(MAPPER.readTree("{\"version\":3,\"base_amount\":1}")))
                .isEqualTo(3L);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{}|version|VALIDATION_REQUIRED",
        "{\"version\":null}|version|VALIDATION_REQUIRED",
        "{\"version\":\"1\"}|version|VALIDATION_INVALID_FORMAT",
        "{\"version\":1.5}|version|VALIDATION_INVALID_FORMAT",
        "{\"version\":-1}|version|VALIDATION_OUT_OF_RANGE",
        "[]|body|VALIDATION_INVALID_FORMAT"
    })
    void requireVersion_should_rejectMissingOrMalformedVersion(String body, String field, MarketErrorCode code) {
        assertThatThrownBy(() -> AuctionVersionGuard.requireVersion(MAPPER.readTree(body)))
                .isInstanceOfSatisfying(InvalidRequestException.class, invalid -> {
                    assertThat(invalid.getField()).isEqualTo(field);
                    assertThat(invalid.getFieldCode()).isEqualTo(code);
                });
    }

    @Test
    void requireMatch_should_acceptTheCurrentVersion() {
        assertThatCode(() -> AuctionVersionGuard.requireMatch(auctionAt(2L), 2L)).doesNotThrowAnyException();
    }

    @Test
    void requireMatch_should_conflict_when_versionIsStale() {
        assertThatThrownBy(() -> AuctionVersionGuard.requireMatch(auctionAt(2L), 1L))
                .isInstanceOfSatisfying(AuctionVersionConflictException.class, conflict -> {
                    assertThat(conflict.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(conflict.getCode()).isEqualTo(MarketErrorCode.MARKET_AUCTION_VERSION_CONFLICT);
                    assertThat(conflict.getParams()).containsEntry("currentVersion", 2L);
                });
    }

    @Test
    void lostUpdate_should_mapAConcurrentFlushToTheSameConflict() {
        ObjectOptimisticLockingFailureException cause =
                new ObjectOptimisticLockingFailureException(AuctionEntity.class, "id");

        AuctionVersionConflictException conflict = AuctionVersionGuard.lostUpdate(cause);

        assertThat(conflict.getCode()).isEqualTo(MarketErrorCode.MARKET_AUCTION_VERSION_CONFLICT);
        assertThat(conflict.getCause()).isSameAs(cause);
    }

    private static AuctionEntity auctionAt(long version) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        ReflectionTestUtils.setField(auction, "version", version);
        return auction;
    }
}
