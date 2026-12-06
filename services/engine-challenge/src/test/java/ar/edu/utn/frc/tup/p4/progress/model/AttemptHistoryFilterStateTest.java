package ar.edu.utn.frc.tup.p4.progress.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("AttemptHistoryFilterState Unit Tests")
class AttemptHistoryFilterStateTest {

    @ParameterizedTest
    @ValueSource(strings = {"passed", "failed", "pendingCorrection", "inProgress"})
    @DisplayName("fromWire parses exact wire names")
    void fromWireParsesValidNames(String wire) {
        AttemptHistoryFilterState state = AttemptHistoryFilterState.fromWire(wire);
        assertThat(state).isNotNull();
        assertThat(state.wireValue()).isEqualTo(wire);
    }

    @Test
    @DisplayName("fromWire returns null on null input")
    void fromWireReturnsNullOnNull() {
        assertThat(AttemptHistoryFilterState.fromWire(null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"notStarted", "PASSED", "unknown", "in_progress", ""})
    @DisplayName("fromWire throws ValidationException on invalid or notStarted values")
    void fromWireThrowsOnInvalid(String invalid) {
        assertThatThrownBy(() -> AttemptHistoryFilterState.fromWire(invalid))
                .isInstanceOf(ValidationException.class)
                .satisfies(ex -> {
                    ValidationException val = (ValidationException) ex;
                    assertThat(val.getCode()).isEqualTo(EngineErrorCode.VALIDATION_ERROR);
                    assertThat(val.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_INVALID_VALUE);
                    assertThat(val.getParams()).containsEntry("allowed",
                            List.of("passed", "failed", "pendingCorrection", "inProgress"));
                });
    }
}
