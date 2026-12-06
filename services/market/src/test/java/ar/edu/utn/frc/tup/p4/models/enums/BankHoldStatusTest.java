package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BankHoldStatus}.
 */
class BankHoldStatusTest {

    @ParameterizedTest(name = "canonical code \"{0}\" resolves to itself")
    @EnumSource(value = BankHoldStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "UNKNOWN")
    @DisplayName("Given a canonical Banco wire code, when fromWireCode is called, then it resolves to the matching constant")
    void resolvesCanonicalCodeToItself(BankHoldStatus status) {
        assertThat(BankHoldStatus.fromWireCode(status.name())).isEqualTo(status);
    }

    private static Stream<Arguments> mixedCaseCodes() {
        return Stream.of(
                Arguments.of("pending", BankHoldStatus.PENDING),
                Arguments.of("Committed", BankHoldStatus.COMMITTED),
                Arguments.of("rElEaSeD", BankHoldStatus.RELEASED));
    }

    @ParameterizedTest(name = "mixed-case code \"{0}\" resolves to {1}")
    @MethodSource("mixedCaseCodes")
    @DisplayName("Given a wire code in a different case, when fromWireCode is called, then it resolves to the matching constant")
    void resolvesMixedCaseCode(String wireCode, BankHoldStatus expected) {
        assertThat(BankHoldStatus.fromWireCode(wireCode)).isEqualTo(expected);
    }

    private static Stream<Arguments> whitespacePaddedCodes() {
        return Stream.of(
                Arguments.of("  PENDING  ", BankHoldStatus.PENDING),
                Arguments.of("\tcommitted\n", BankHoldStatus.COMMITTED));
    }

    @ParameterizedTest(name = "whitespace-padded code resolves to {1}")
    @MethodSource("whitespacePaddedCodes")
    @DisplayName("Given a wire code padded with leading/trailing whitespace (including tab/newline), when fromWireCode is called, then it resolves to the matching constant")
    void resolvesWhitespacePaddedCode(String wireCode, BankHoldStatus expected) {
        assertThat(BankHoldStatus.fromWireCode(wireCode)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "null wire code resolves to UNKNOWN")
    @NullSource
    @DisplayName("Given a null wire code, when fromWireCode is called, then it resolves to UNKNOWN without throwing")
    void resolvesNullToUnknown(String wireCode) {
        assertThat(BankHoldStatus.fromWireCode(wireCode)).isEqualTo(BankHoldStatus.UNKNOWN);
    }

    @ParameterizedTest(name = "blank wire code \"{0}\" resolves to UNKNOWN")
    @ValueSource(strings = {"", "   ", "\t"})
    @DisplayName("Given a blank wire code, when fromWireCode is called, then it resolves to UNKNOWN without throwing")
    void resolvesBlankToUnknown(String wireCode) {
        assertThat(BankHoldStatus.fromWireCode(wireCode)).isEqualTo(BankHoldStatus.UNKNOWN);
    }

    @ParameterizedTest(name = "unrecognized wire code \"{0}\" resolves to UNKNOWN")
    @ValueSource(strings = {"CANCELLED", "HOLD_CREATED", "PEND ING", "CONFIRMED", "EXPIRED"})
    @DisplayName("Given an unrecognized wire code, when fromWireCode is called, then it resolves to UNKNOWN without throwing")
    void resolvesUnrecognizedToUnknown(String wireCode) {
        assertThat(BankHoldStatus.fromWireCode(wireCode)).isEqualTo(BankHoldStatus.UNKNOWN);
    }

    @ParameterizedTest(name = "literal \"{0}\" resolves to UNKNOWN via the fallback path")
    @ValueSource(strings = {"UNKNOWN", "unknown"})
    @DisplayName("Given the literal sentinel wire code, when fromWireCode is called, then it resolves to UNKNOWN via the fallback, proving UNKNOWN is excluded from the index")
    void resolvesLiteralUnknownStringToUnknown(String wireCode) {
        assertThat(BankHoldStatus.fromWireCode(wireCode)).isEqualTo(BankHoldStatus.UNKNOWN);
    }

    @Test
    @DisplayName("Given the hold-status vocabulary, when its constants are inspected, then exactly four exist")
    void hasExactlyFourConstants() {
        assertThat(BankHoldStatus.values()).hasSize(4);
    }
}
