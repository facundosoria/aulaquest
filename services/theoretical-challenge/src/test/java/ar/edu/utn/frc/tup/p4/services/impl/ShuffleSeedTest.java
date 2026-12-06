package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** TIP-02 (revision PR #187): sin clave configurada, fuera de prod, el servicio arranca igual. */
class ShuffleSeedTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    @DisplayName("TIP-02: sin clave usa una aleatoria de la corrida, estable en la instancia y distinta entre instancias")
    void aMissingSecretFallsBackToARandomKey(final String secret) {
        final ShuffleSeed first = new ShuffleSeed(secret);

        assertThat(first.derive("intento|pregunta")).isEqualTo(first.derive("intento|pregunta"));
        assertThat(new ShuffleSeed(secret).derive("intento|pregunta")).isNotEqualTo(first.derive("intento|pregunta"));
    }
}
