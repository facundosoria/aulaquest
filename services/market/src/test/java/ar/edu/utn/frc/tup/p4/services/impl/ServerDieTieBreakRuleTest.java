package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Server die tie-break rule (DEC-014)")
class ServerDieTieBreakRuleTest {

    private static final List<AuctionBidCandidate> TIED = List.of(
            new AuctionBidCandidate(3L, BigDecimal.TEN),
            new AuctionBidCandidate(7L, BigDecimal.TEN),
            new AuctionBidCandidate(9L, BigDecimal.TEN));

    @Test
    void name_should_identifyTheDec014Die() {
        assertThat(new ServerDieTieBreakRule(bound -> 0).name()).isEqualTo("SERVER_DIE_DEC_014");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void draw_should_returnTheFaceOfTheDie_when_itIsInsideTheCandidates(int face) {
        List<Integer> bounds = new ArrayList<>();
        ServerDieTieBreakRule rule = new ServerDieTieBreakRule(bound -> {
            bounds.add(bound);
            return face;
        });

        assertThat(rule.draw(TIED)).isEqualTo(face);
        assertThat(bounds).containsExactly(TIED.size());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 3})
    void draw_should_fail_when_theRandomSourceLeavesTheBound(int face) {
        ServerDieTieBreakRule rule = new ServerDieTieBreakRule(bound -> face);

        assertThatThrownBy(() -> rule.draw(TIED)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void draw_should_reject_when_thereIsNoTie() {
        ServerDieTieBreakRule rule = new ServerDieTieBreakRule(bound -> 0);

        assertThatThrownBy(() -> rule.draw(TIED.subList(0, 1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rule.draw(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void secureSource_should_stayInsideTheBound() {
        SecureAuctionDrawRandomSource source = new SecureAuctionDrawRandomSource();
        for (int i = 0; i < 200; i++) {
            assertThat(source.nextInt(3)).isBetween(0, 2);
        }
    }
}
