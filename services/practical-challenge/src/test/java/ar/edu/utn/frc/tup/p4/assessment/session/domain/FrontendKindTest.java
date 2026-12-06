package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class FrontendKindTest {

    @Test
    void keepsTheClosedSetOfStableValueNames() {
        assertThat(Arrays.stream(FrontendKind.values()).map(Enum::name))
                .containsExactly("NONE", "ANGULAR", "TYPESCRIPT", "JAVASCRIPT", "STATIC");
    }

    @Test
    void defaultsToNone() {
        assertThat(FrontendKind.DEFAULT).isEqualTo(FrontendKind.NONE);
    }

    @Test
    void resolvesAStoredNameIgnoringCaseAndSurroundingBlanks() {
        assertThat(FrontendKind.fromStoredName("ANGULAR")).isEqualTo(FrontendKind.ANGULAR);
        assertThat(FrontendKind.fromStoredName("  typescript ")).isEqualTo(FrontendKind.TYPESCRIPT);
        assertThat(FrontendKind.fromStoredName("Static")).isEqualTo(FrontendKind.STATIC);
    }

    @Test
    void mapsEachKindToTheLanguageSectionOfItsToolchain() {
        assertThat(FrontendKind.NONE.toolchainLanguage()).isEmpty();
        assertThat(FrontendKind.JAVASCRIPT.toolchainLanguage()).contains(ProgrammingLanguage.JAVASCRIPT);
        assertThat(FrontendKind.STATIC.toolchainLanguage()).contains(ProgrammingLanguage.JAVASCRIPT);
        assertThat(FrontendKind.ANGULAR.toolchainLanguage()).contains(ProgrammingLanguage.TYPESCRIPT);
        assertThat(FrontendKind.TYPESCRIPT.toolchainLanguage()).contains(ProgrammingLanguage.TYPESCRIPT);
    }

    @Test
    void declaresTheDevServerPortOfEachKindAndNoneForNone() {
        assertThat(FrontendKind.NONE.devServerPort()).isEmpty();
        assertThat(FrontendKind.ANGULAR.devServerPort()).hasValue(4200);
        assertThat(FrontendKind.TYPESCRIPT.devServerPort()).hasValue(5173);
        assertThat(FrontendKind.JAVASCRIPT.devServerPort()).hasValue(5173);
        assertThat(FrontendKind.STATIC.devServerPort()).hasValue(5173);
    }

    @Test
    void everyKindWithAToolchainHasAPortAndOnlyThoseDo() {
        for (FrontendKind kind : FrontendKind.values()) {
            assertThat(kind.devServerPort().isPresent()).as(kind.name()).isEqualTo(kind.toolchainLanguage().isPresent());
        }
    }

    @Test
    void neverReturnsNullForMissingOrUnknownNames() {
        assertThat(FrontendKind.fromStoredName(null)).isEqualTo(FrontendKind.NONE);
        assertThat(FrontendKind.fromStoredName("")).isEqualTo(FrontendKind.NONE);
        assertThat(FrontendKind.fromStoredName("   ")).isEqualTo(FrontendKind.NONE);
        assertThat(FrontendKind.fromStoredName("REACT")).isEqualTo(FrontendKind.NONE);
    }
}
