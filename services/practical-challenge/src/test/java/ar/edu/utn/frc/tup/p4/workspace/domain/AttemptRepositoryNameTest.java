package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidRepositoryNameException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttemptRepositoryNameTest {

    @Test
    void alwaysAppendsTheOrdinalIncludingTheFirstAttempt() {
        AttemptRepositoryName name = AttemptRepositoryName.of("suma-de-enteros-prof", "12345678", 1);

        assertThat(name.name()).isEqualTo("suma-de-enteros-prof-12345678-1");
        assertThat(name.ordinal()).isOne();
    }

    @Test
    void appendsTheOrdinalAfterTheLegajo() {
        assertThat(AttemptRepositoryName.of("suma", "12345678", 2).name())
                .isEqualTo("suma-12345678-2");
        assertThat(AttemptRepositoryName.of("suma", "12345678", 999).name())
                .isEqualTo("suma-12345678-999");
    }

    @Test
    void appendsEveryOrdinalWithoutPadding() {
        assertThat(AttemptRepositoryName.of("suma", "12345678", 1).name()).endsWith("-1");
        assertThat(AttemptRepositoryName.of("suma", "12345678", 9).name()).endsWith("-9");
        assertThat(AttemptRepositoryName.of("suma", "12345678", 10).name()).endsWith("-10");
        assertThat(AttemptRepositoryName.of("suma", "12345678", 99).name()).endsWith("-99");
        assertThat(AttemptRepositoryName.of("suma", "12345678", 100).name()).endsWith("-100");
        assertThat(AttemptRepositoryName.of("suma", "12345678", 999).name()).endsWith("-999");
    }

    @Test
    void preservesTheLegajoCaseInTheName() {
        AttemptRepositoryName name = AttemptRepositoryName.of("suma", "AbC-123", 1);

        assertThat(name.name()).isEqualTo("suma-AbC-123-1");
    }

    @Test
    void reachesTheProviderLimitWithoutOverflowingIt() {
        AttemptRepositoryName name = AttemptRepositoryName.of("a".repeat(75), "b".repeat(20), 999);

        assertThat(name.name()).hasSize(100);
    }

    @Test
    void rejectsALegajoThatCannotNameARepository() {
        assertThatThrownBy(() -> AttemptRepositoryName.of("suma", "b".repeat(21), 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> AttemptRepositoryName.of("suma", "123 456", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> AttemptRepositoryName.of("suma", null, 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
    }

    @Test
    void rejectsInvalidTemplateSlugs() {
        assertThatThrownBy(() -> AttemptRepositoryName.of(null, "123", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> AttemptRepositoryName.of("-suma", "123", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> AttemptRepositoryName.of("a".repeat(76), "123", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
    }

    @Test
    void rejectsInvalidOrdinalsAndConstructedNames() {
        assertThatThrownBy(() -> AttemptRepositoryName.of("suma", "123", 0))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> AttemptRepositoryName.of("suma", "123", 1000))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> new AttemptRepositoryName("", 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> new AttemptRepositoryName("a".repeat(101), 1))
                .isInstanceOf(InvalidRepositoryNameException.class);
    }

    @Test
    void belongsToRecomputesTheExactTrustedInputs() {
        AttemptRepositoryName name = AttemptRepositoryName.of("suma", "AbC-123", 3);

        assertThat(name.belongsTo("suma", "AbC-123")).isTrue();
        assertThat(name.belongsTo("suma", "other")).isFalse();
        assertThat(name.belongsTo("other", "AbC-123")).isFalse();
        assertThat(name.belongsTo(null, "AbC-123")).isFalse();
    }
}
