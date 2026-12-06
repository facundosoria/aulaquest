package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** SEC-06 - El aviso de prod cuando los permisos los decide el header de roles. */
class AuthzModeWarningTest {

    @ParameterizedTest
    @CsvSource({"off, true", "OFF, true", "' off ', true", "shadow, false", "on, false"})
    @DisplayName("SEC-06: solo off escribe el aviso")
    void warnsOnlyWhenOff(final String mode, final boolean warns) {
        assertThat(new AuthzModeWarning(mode).rolesDecide()).isEqualTo(warns);
    }
}
