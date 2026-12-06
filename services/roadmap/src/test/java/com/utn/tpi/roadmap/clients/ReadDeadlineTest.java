package com.utn.tpi.roadmap.clients;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Tiempo total de una lectura paginada. */
class ReadDeadlineTest {

    @Test
    @DisplayName("con tiempo disponible no está vencido")
    void isNotExpiredWithinTheBudget() {
        assertThat(ReadDeadline.after(Duration.ofHours(1)).expired()).isFalse();
    }

    @Test
    @DisplayName("sin tiempo disponible está vencido desde el inicio")
    void isExpiredWithoutBudget() {
        assertThat(ReadDeadline.after(Duration.ZERO).expired()).isTrue();
    }
}
