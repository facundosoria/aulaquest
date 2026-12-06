package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Secure random source of the chest draw (US-12004 T02, DEC-014 precedent)")
class SecureChestDrawRandomSourceTest {

    private final SecureChestDrawRandomSource source = new SecureChestDrawRandomSource();

    @ParameterizedTest
    @ValueSource(ints = {1, 100, 4000})
    void nextInt_should_stayInsideTheBound(int bound) {
        for (int roll = 0; roll < 10_000; roll++) {
            assertThat(source.nextInt(bound)).isBetween(0, bound - 1);
        }
    }

    @Test
    void nextInt_withBoundOne_should_alwaysBeZero() {
        for (int roll = 0; roll < 1000; roll++) {
            assertThat(source.nextInt(1)).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void nextInt_should_reject_aBoundBelowOne(int bound) {
        assertThatThrownBy(() -> source.nextInt(bound)).isInstanceOf(IllegalArgumentException.class);
    }
}
