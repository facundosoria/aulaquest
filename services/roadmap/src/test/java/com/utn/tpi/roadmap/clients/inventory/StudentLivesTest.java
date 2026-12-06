package com.utn.tpi.roadmap.clients.inventory;

import com.utn.tpi.roadmap.models.LivesPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-15.4: las vidas que cuentan para iniciar un desafío son las libres, y
 * solo recuperación y LLM se eximen de tenerlas.
 */
class StudentLivesTest {

    @Test
    @DisplayName("Una vida reservada por un intento abierto no cuenta como libre")
    void reservedLivesAreNotFree() {
        assertThat(lives(2, 2).hasLives()).isFalse();
        assertThat(lives(2, 1).hasLives()).isTrue();
        assertThat(lives(2, 1).freeLives()).isEqualTo(1);
    }

    @Test
    @DisplayName("Sin vidas vigentes no hay vidas libres")
    void noActiveLivesMeansNoFreeLives() {
        assertThat(lives(0, 0).hasLives()).isFalse();
    }

    @Test
    @DisplayName("Solo recuperación y LLM se inician sin vidas libres")
    void onlyRecoveryAndLlmAreExempt() {
        assertThat(LivesPolicy.STANDARD.exemptFromLivesCheck()).isFalse();
        assertThat(LivesPolicy.RECOVERY.exemptFromLivesCheck()).isTrue();
        assertThat(LivesPolicy.LLM.exemptFromLivesCheck()).isTrue();
    }

    @Test
    @DisplayName("Solo la recuperación se ofrece únicamente sin vidas libres (#236)")
    void onlyRecoveryIsOfferedOnlyWithoutLives() {
        assertThat(LivesPolicy.STANDARD.offeredOnlyWithoutLives()).isFalse();
        assertThat(LivesPolicy.RECOVERY.offeredOnlyWithoutLives()).isTrue();
        assertThat(LivesPolicy.LLM.offeredOnlyWithoutLives()).isFalse();
    }

    private static StudentLives lives(int active, int reserved) {
        return new StudentLives(UUID.randomUUID(), UUID.randomUUID(), active, reserved);
    }
}
