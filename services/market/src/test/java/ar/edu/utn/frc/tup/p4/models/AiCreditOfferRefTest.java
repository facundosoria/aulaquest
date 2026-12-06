package ar.edu.utn.frc.tup.p4.models;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AiCreditOfferRefTest {

    @Test
    void buildsTheCanonicalDecimalOfferReference() {
        assertThat(AiCreditOfferRef.of(42L)).isEqualTo("42");
    }

    @Test
    void neverAddsSignOrLeadingZeros() {
        assertThat(AiCreditOfferRef.of(7L)).isEqualTo("7");
        assertThat(AiCreditOfferRef.of(Long.MAX_VALUE)).isEqualTo("9223372036854775807");
    }

    @Test
    void rejectsAMissingOffer() {
        assertThatNullPointerException().isThrownBy(() -> AiCreditOfferRef.of(null));
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    void rejectsANonPositiveOffer(long offerId) {
        assertThatIllegalArgumentException().isThrownBy(() -> AiCreditOfferRef.of(offerId));
    }
}
