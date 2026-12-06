package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The stack a request names must agree with the fields the same request states: a stack is one combination of
 * technology, framework and persistence, so it cannot be honoured next to a contradicting language, frontend,
 * persistence or technology selection. A field the request leaves out is not compared at all.
 */
class ChallengeStackAgreementTest {

    private static final Stack JAVA_H2 = stack("spring-boot-jpa-h2", "java", "jpa_h2");
    private static final Stack JAVA = stack("spring-boot", "java", "none");
    private static final Stack CSHARP = stack("aspnet-core", "csharp", "none");

    @Test
    void aStackAgreesWithARequestThatStatesNothingElse() {
        assertThatCode(() -> ChallengeStackAgreement.require(JAVA_H2, null, null, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void aStackAgreesWithTheFieldsThatNameItsOwnCombination() {
        assertThatCode(() -> ChallengeStackAgreement.require(JAVA_H2, ProgrammingLanguage.JAVA,
                FrontendKind.NONE, PersistenceKind.H2, List.of("java", "h2")))
                .doesNotThrowAnyException();
    }

    @Test
    void aStackOfAnotherLanguageIsRefused() {
        assertThatThrownBy(() -> ChallengeStackAgreement.require(JAVA_H2, ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, null, null))
                .isInstanceOf(CompositionException.class)
                .hasMessage("language CSHARP disagrees with the stack spring-boot-jpa-h2, which runs java")
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT));
    }

    @Test
    void aStackNextToAFrontendIsAcceptedBecauseTheStackNamesOnlyTheBackend() {
        assertThatCode(() -> ChallengeStackAgreement.require(JAVA_H2, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR, PersistenceKind.H2, null))
                .doesNotThrowAnyException();
        assertThatCode(() -> ChallengeStackAgreement.require(JAVA, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void aCSharpStackWithoutAFrontendAgrees() {
        Stack efcore = stack("aspnet-core-efcore-sqlite", "csharp", "sqlite");

        assertThatCode(() -> ChallengeStackAgreement.require(efcore, ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, null, List.of("csharp")))
                .doesNotThrowAnyException();
    }

    @Test
    void aStackThatDoesNotKeepTheStatedPersistenceIsRefused() {
        assertThatThrownBy(() -> ChallengeStackAgreement.require(JAVA, ProgrammingLanguage.JAVA,
                FrontendKind.NONE, PersistenceKind.H2, null))
                .isInstanceOf(CompositionException.class)
                .hasMessage("persistence_kind H2 disagrees with the stack spring-boot, which runs with none")
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT));
    }

    @Test
    void aStackOutsideTheSelectedTechnologiesIsRefused() {
        assertThatThrownBy(() -> ChallengeStackAgreement.require(JAVA_H2, null, null, null, List.of("csharp")))
                .isInstanceOf(CompositionException.class)
                .hasMessage("technologies [csharp] disagree with the stack spring-boot-jpa-h2, which runs java")
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT));
    }

    @Test
    void aStackOfTheSelectedTechnologiesAgrees() {
        assertThatCode(() -> ChallengeStackAgreement.require(CSHARP, ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, null, List.of("csharp")))
                .doesNotThrowAnyException();
    }

    private static Stack stack(String id, String technologyId, String persistence) {
        return new Stack(id, technologyId, "csharp".equals(technologyId) ? "aspnet_core" : "spring_boot",
                persistence, "HTTP_SERVICE", ".", 8080, null, null, "/v3/api-docs",
                "/swagger-ui/index.html", "java21-spring", "PLANNED");
    }
}
