package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChallengeCompositionRulesTest {

    @Test
    void aRequestWithNeitherFieldKeepsTheLegacyShapeForEveryLanguage() {
        for (ProgrammingLanguage language : ProgrammingLanguage.values()) {
            assertThatCode(() -> ChallengeCompositionRules.validate(request(language, null, null),
                    FrontendKind.NONE)).doesNotThrowAnyException();
        }
    }

    @Test
    void standaloneJavaScriptAcceptsEitherExplicitFunction() {
        for (ExecutionFunction function : ExecutionFunction.values()) {
            assertThatCode(() -> ChallengeCompositionRules.validate(
                    request(ProgrammingLanguage.JAVASCRIPT, 1, function), FrontendKind.NONE))
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void standaloneJavaScriptWithAVersionButNoFunctionIsRefusedNotDefaulted() {
        assertCode(request(ProgrammingLanguage.JAVASCRIPT, 1, null), FrontendKind.NONE,
                PracticalErrorCode.EXECUTION_FUNCTION_REQUIRED);
    }

    @Test
    void aFunctionWithoutItsVersionIsRefused() {
        assertCode(request(ProgrammingLanguage.JAVASCRIPT, null, ExecutionFunction.FRONTEND), FrontendKind.NONE,
                PracticalErrorCode.COMPOSITION_VERSION_REQUIRED);
    }

    @Test
    void anUnknownVersionIsRefusedWhateverTheFunction() {
        assertCode(request(ProgrammingLanguage.JAVASCRIPT, 2, ExecutionFunction.FRONTEND), FrontendKind.NONE,
                PracticalErrorCode.COMPOSITION_VERSION_UNSUPPORTED);
        assertCode(request(ProgrammingLanguage.JAVA, 0, null), FrontendKind.NONE,
                PracticalErrorCode.COMPOSITION_VERSION_UNSUPPORTED);
    }

    @Test
    void theFunctionIsNeverAcceptedForAnythingButStandaloneJavaScript() {
        for (ProgrammingLanguage language : ProgrammingLanguage.values()) {
            if (language != ProgrammingLanguage.JAVASCRIPT) {
                assertCode(request(language, 1, ExecutionFunction.BACKEND), FrontendKind.NONE,
                        PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE);
            }
        }
        assertCode(request(ProgrammingLanguage.JAVA, 1, ExecutionFunction.FRONTEND), FrontendKind.ANGULAR,
                PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE);
        assertCode(request(ProgrammingLanguage.JAVASCRIPT, 1, ExecutionFunction.BACKEND), FrontendKind.STATIC,
                PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE);
    }

    @Test
    void aVersionAloneIsValidForNonJavaScriptChallenges() {
        assertThatCode(() -> ChallengeCompositionRules.validate(request(ProgrammingLanguage.CSHARP, 1, null),
                FrontendKind.NONE)).doesNotThrowAnyException();
        assertThatCode(() -> ChallengeCompositionRules.validate(request(ProgrammingLanguage.JAVA, 1, null),
                FrontendKind.ANGULAR)).doesNotThrowAnyException();
    }

    @Test
    void aLegacyReplayWithoutCompositionIsAcceptedEvenForAPublishedFunction() {
        PracticalChallengeEntity published = published(1, ExecutionFunction.BACKEND);

        assertThatCode(() -> ChallengeCompositionRules.requireSameAsPublished(published,
                request(ProgrammingLanguage.JAVASCRIPT, null, null))).doesNotThrowAnyException();
    }

    @Test
    void aReplayThatNamesThePublishedCompositionIsAccepted() {
        PracticalChallengeEntity published = published(1, ExecutionFunction.BACKEND);

        assertThatCode(() -> ChallengeCompositionRules.requireSameAsPublished(published,
                request(ProgrammingLanguage.JAVASCRIPT, 1, ExecutionFunction.BACKEND))).doesNotThrowAnyException();
    }

    @Test
    void aReplayThatNamesAnotherCompositionIsAConflictAndNeverAnOverwrite() {
        PracticalChallengeEntity published = published(1, ExecutionFunction.BACKEND);

        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(published,
                request(ProgrammingLanguage.JAVASCRIPT, 1, ExecutionFunction.FRONTEND)))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
        assertThat(published.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
    }

    @Test
    void aLegacyChallengeCannotBePromotedByAReplay() {
        PracticalChallengeEntity legacy = published(null, null);

        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(legacy,
                request(ProgrammingLanguage.JAVASCRIPT, 1, ExecutionFunction.FRONTEND)))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
        assertThat(legacy.getCompositionVersion()).isNull();
        assertThat(legacy.getExecutionFunction()).isNull();
    }

    @Test
    void aReplayThatChangesTheLanguageOfTheChallengeIsAConflict() {
        PracticalChallengeEntity stored = builtAs(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                target(ProgrammingLanguage.CSHARP, null, null)))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
    }

    @Test
    void aReplayThatChangesTheFrontendOfTheChallengeIsAConflict() {
        PracticalChallengeEntity stored = builtAs(ProgrammingLanguage.JAVA, FrontendKind.NONE, null);

        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                target(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null)))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
    }

    @Test
    void aReplayThatNamesNoFrontendKeepsTheStoredOne() {
        PracticalChallengeEntity stored = builtAs(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null);

        assertThatCode(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                target(ProgrammingLanguage.JAVA, FrontendKind.NONE, null))).doesNotThrowAnyException();
    }

    @Test
    void aReplayThatChangesTheStackOfTheChallengeIsAConflict() {
        PracticalChallengeEntity stored = builtAs(ProgrammingLanguage.CSHARP, FrontendKind.NONE,
                "aspnet-core-efcore-sqlite");

        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                target(ProgrammingLanguage.CSHARP, null, "aspnet-core")))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
    }

    @Test
    void aStackCannotBeAttachedToAPublishedChallengeByAReplay() {
        PracticalChallengeEntity stored = builtAs(ProgrammingLanguage.CSHARP, FrontendKind.NONE, null);

        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                target(null, null, "aspnet-core")))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
    }

    @Test
    void aReplayThatStatesNoTargetKeepsTheAnswerItAlwaysHad() {
        PracticalChallengeEntity stored = builtAs(ProgrammingLanguage.CSHARP, FrontendKind.NONE,
                "aspnet-core-efcore-sqlite");

        assertThatCode(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                request(ProgrammingLanguage.CSHARP, null, null))).doesNotThrowAnyException();
    }

    @Test
    void h2PersistenceIsValidOnlyForJavaWithAVersion() {
        assertThatCode(() -> ChallengeCompositionRules.validate(persistent(ProgrammingLanguage.JAVA, 1),
                FrontendKind.ANGULAR)).doesNotThrowAnyException();
        assertCode(persistent(ProgrammingLanguage.JAVA, null), FrontendKind.NONE,
                PracticalErrorCode.COMPOSITION_VERSION_REQUIRED);
        for (ProgrammingLanguage language : ProgrammingLanguage.values()) {
            if (language != ProgrammingLanguage.JAVA) {
                assertCode(persistent(language, 1), FrontendKind.NONE,
                        PracticalErrorCode.PERSISTENCE_KIND_NOT_APPLICABLE);
            }
        }
    }

    @Test
    void aCodeInlineJavaScriptChallengeDeclaresNoFunction() {
        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            PracticalChallengeRequest inline = request(ProgrammingLanguage.JAVASCRIPT, 1, null);
            inline.setType(type);
            assertThatCode(() -> ChallengeCompositionRules.validate(inline, FrontendKind.NONE))
                    .doesNotThrowAnyException();

            PracticalChallengeRequest withFunction = request(ProgrammingLanguage.JAVASCRIPT, 1,
                    ExecutionFunction.BACKEND);
            withFunction.setType(type);
            assertCode(withFunction, FrontendKind.NONE, PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE);
            assertThatThrownBy(() -> ChallengeCompositionRules.validate(withFunction, FrontendKind.NONE))
                    .hasMessageContaining("never run");
        }
        assertCode(request(ProgrammingLanguage.JAVASCRIPT, 1, null), FrontendKind.NONE,
                PracticalErrorCode.EXECUTION_FUNCTION_REQUIRED);
    }

    @Test
    void aVirtualPeerCodeReviewJavaScriptDeclaresNoFunction() {
        PracticalChallengeRequest review = request(ProgrammingLanguage.JAVASCRIPT, 1, null);
        review.setType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        assertThatCode(() -> ChallengeCompositionRules.validate(review, FrontendKind.NONE))
                .doesNotThrowAnyException();

        PracticalChallengeRequest withFunction = request(ProgrammingLanguage.JAVASCRIPT, 1,
                ExecutionFunction.BACKEND);
        withFunction.setType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        assertCode(withFunction, FrontendKind.NONE, PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE);
        assertThatThrownBy(() -> ChallengeCompositionRules.validate(withFunction, FrontendKind.NONE))
                .hasMessageContaining("never run");
    }

    @Test
    void aCodeInlineChallengeTakesNoPersistence() {
        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            PracticalChallengeRequest inline = PracticalChallengeRequest.builder().type(type)
                    .language(ProgrammingLanguage.JAVA).compositionVersion(1)
                    .persistenceKind(PersistenceKind.H2).build();

            assertCode(inline, FrontendKind.NONE, PracticalErrorCode.PERSISTENCE_KIND_NOT_APPLICABLE);

            // The inline reason leads, also in a language the Java-only persistence rule would name first.
            PracticalChallengeRequest javaScript = PracticalChallengeRequest.builder().type(type)
                    .language(ProgrammingLanguage.JAVASCRIPT).compositionVersion(1)
                    .persistenceKind(PersistenceKind.H2).build();
            assertThatThrownBy(() -> ChallengeCompositionRules.validate(javaScript, FrontendKind.NONE))
                    .hasMessageContaining("shows one file");
        }
        assertThat(ChallengeCompositionRules.persistenceProblem(null)).isEmpty();
        assertThat(ChallengeCompositionRules.persistenceProblem(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS))
                .isEmpty();
    }

    @Test
    void aReplayMustNameTheStoredPersistenceAndALegacyReplayIsAccepted() {
        PracticalChallengeEntity stored = PracticalChallengeEntity.builder().id("c-1").compositionVersion(1)
                .persistenceKind(PersistenceKind.H2).build();
        PracticalChallengeEntity none = published(1, null);

        assertThatCode(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                persistent(ProgrammingLanguage.JAVA, 1))).doesNotThrowAnyException();
        assertThatCode(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                request(ProgrammingLanguage.JAVA, null, null))).doesNotThrowAnyException();
        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(none,
                persistent(ProgrammingLanguage.JAVA, 1)))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
        assertThatThrownBy(() -> ChallengeCompositionRules.requireSameAsPublished(stored,
                request(ProgrammingLanguage.JAVA, 1, null)))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));
        assertThat(none.getPersistenceKind()).isNull();
    }

    private static PracticalChallengeRequest persistent(ProgrammingLanguage language, Integer version) {
        return PracticalChallengeRequest.builder().language(language).compositionVersion(version)
                .persistenceKind(PersistenceKind.H2).build();
    }

    private static void assertCode(PracticalChallengeRequest request, FrontendKind kind, PracticalErrorCode code) {
        assertThatThrownBy(() -> ChallengeCompositionRules.validate(request, kind))
                .isInstanceOfSatisfying(CompositionException.class,
                        failure -> assertThat(failure.code()).isEqualTo(code));
    }

    private static PracticalChallengeRequest request(ProgrammingLanguage language, Integer version,
            ExecutionFunction function) {
        return PracticalChallengeRequest.builder().language(language).compositionVersion(version)
                .executionFunction(function).build();
    }

    private static PracticalChallengeEntity published(Integer version, ExecutionFunction function) {
        return PracticalChallengeEntity.builder().id("c-1").compositionVersion(version)
                .executionFunction(function).build();
    }

    private static PracticalChallengeRequest target(ProgrammingLanguage language, FrontendKind frontend,
            String stackId) {
        return PracticalChallengeRequest.builder().language(language).frontendKind(frontend).stackId(stackId)
                .build();
    }

    private static PracticalChallengeEntity builtAs(ProgrammingLanguage language, FrontendKind frontend,
            String stackId) {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("type").frontendKind(frontend)
                .profile(ProfileEntity.builder()
                        .language(LanguageEntity.builder().id(language.name().toLowerCase(java.util.Locale.ROOT))
                                .name(language.name()).build())
                        .build())
                .build();
        return PracticalChallengeEntity.builder().id("c-1").challengeType(type).stackId(stackId)
                .compositionVersion(1).build();
    }
}
