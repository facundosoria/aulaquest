package ar.edu.utn.frc.tup.p4.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU107-CA1 - issue #93: el status de la excepcion sale del codigo y los datos variables son inmutables.
 */
class TheoryExceptionTest {

    @Test
    @DisplayName("HU107-CA1 · issue #93 · sin datos: el status sale del codigo y los params quedan vacios")
    void withoutDataHasEmptyParams() {
        final TheoryException exception = new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_NOT_WIZARD, "no es mago");

        assertThat(exception.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_NOT_WIZARD);
        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getReason()).isEqualTo("no es mago");
        assertThat(exception.params()).isEmpty();
        assertThat(exception.getCause()).isNull();
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · con causa: la conserva y no agrega params")
    void keepsTheCause() {
        final IllegalStateException cause = new IllegalStateException("boom");

        final TheoryException exception = new TheoryException(TheoryErrorCode.CONFLICT, "choque", cause);

        assertThat(exception.getCause()).isSameAs(cause);
        assertThat(exception.params()).isEmpty();
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · los params se copian y no se pueden modificar")
    void paramsAreImmutableCopies() {
        final Map<String, Object> data = new HashMap<>();
        data.put("min", 2);

        final TheoryException exception =
                new TheoryException(TheoryErrorCode.THEORY_CONTENT_WIZARD_MIN_OPTIONS, "pocas", data);
        data.put("extra", 1);

        assertThat(exception.params()).containsExactly(Map.entry("min", 2));
        assertThatThrownBy(() -> exception.params().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
    }
}
