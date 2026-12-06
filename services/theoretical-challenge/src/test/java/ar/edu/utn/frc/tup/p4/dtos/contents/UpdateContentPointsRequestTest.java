package ar.edu.utn.frc.tup.p4.dtos.contents;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - HU49: la misma version no puede venir dos veces en los puntajes de un contenido.
 */
class UpdateContentPointsRequestTest {

    private static QuestionPointsRequest points(final Long versionId) {
        return new QuestionPointsRequest(versionId, new BigDecimal("50.00"));
    }

    @Test
    @DisplayName("HU107-CA1 · HU49 · una version repetida no cumple isEachItemOnce")
    void repeatedVersionIsRejected() {
        assertThat(new UpdateContentPointsRequest(List.of(points(1L), points(1L))).isEachItemOnce()).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU49 · versiones distintas cumplen isEachItemOnce")
    void distinctVersionsAreAccepted() {
        assertThat(new UpdateContentPointsRequest(List.of(points(1L), points(2L))).isEachItemOnce()).isTrue();
    }

    @Test
    @DisplayName("HU107-CA1 · HU49 · sin items, o con elementos y versiones nulos, no es esta regla la que falla")
    void nullsAreLeftToTheOtherValidations() {
        assertThat(new UpdateContentPointsRequest(null).isEachItemOnce()).isTrue();
        assertThat(new UpdateContentPointsRequest(Arrays.asList(points(null), null, points(null))).isEachItemOnce())
                .isTrue();
    }
}
