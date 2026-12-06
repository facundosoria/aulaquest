package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The rule matrix of the authoritative resolver, over the real catalog and the real per-type availability. */
class TechnologySelectionResolverTest {

    static final FrontendStackAvailabilityPort ALL_FRONTENDS = language -> switch (language) {
        case JAVA, CSHARP -> List.of(FrontendKind.NONE, FrontendKind.ANGULAR, FrontendKind.TYPESCRIPT,
                FrontendKind.JAVASCRIPT);
        default -> List.of(FrontendKind.NONE);
    };

    private final TechnologySelectionResolver resolver = resolverOver(fullDeployment(), true);

    static MockEnvironment fullDeployment() {
        return new MockEnvironment()
                .withProperty("app.engine.sandbox.mode", "kafka")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "dotnet10-mstest")
                .withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.typescript.enabled", "true")
                .withProperty("app.toolchain.typescript.base-template-repository", "org/typescript")
                .withProperty("app.toolchain.java.frontend.angular.base-template-repository", "org/java-angular")
                .withProperty("app.toolchain.java.frontend.typescript.base-template-repository", "org/java-ts")
                .withProperty("app.toolchain.java.frontend.javascript.base-template-repository", "org/java-js")
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository", "org/csharp-angular")
                .withProperty("app.toolchain.csharp.frontend.typescript.base-template-repository", "org/csharp-ts")
                .withProperty("app.toolchain.csharp.frontend.javascript.base-template-repository", "org/csharp-js");
    }

    static TechnologySelectionResolver resolverOver(MockEnvironment environment, boolean sqlOn) {
        ToolchainProperties properties = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule(), new CSharpToolchainModule()), properties);
        WorkspaceGitProperties git = new WorkspaceGitProperties();
        git.getGithub().setBaseTemplateRepository("org/base-template");
        git.getGithub().setBaseTemplateCommitSha("a".repeat(40));
        SqlFeature sql = sqlOn ? mock(SqlFeature.class) : SqlFeature.disabled();
        if (sqlOn) {
            when(sql.isEnabled()).thenReturn(true);
        }
        ChallengeCompositionAvailability composition = new ChallengeCompositionAvailability(ALL_FRONTENDS,
                properties, null, git);
        return new TechnologySelectionResolver(new PracticalTechnologyCatalogService(registry, sql, ALL_FRONTENDS,
                new StaticAnalyzerRegistry(), properties, null, composition));
    }

    private TechnologySelectionResponse resolve(ExecutionFunction function, String... technologies) {
        return resolver.resolve(new TechnologySelectionRequest(Arrays.asList(technologies), function, null, null));
    }

    @Test
    void javaAloneIsABackendOnlyJavaChallenge() {
        TechnologySelectionResponse answer = resolve(null, "java");

        assertThat(answer.status()).isEqualTo("RESOLVED");
        assertThat(answer.language()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(answer.frontendKind()).isEqualTo(FrontendKind.NONE);
        assertThat(answer.compositionVersion()).isEqualTo(1);
        assertThat(answer.executionFunction()).isNull();
        assertThat(answer.components()).extracting("technology", "role").containsExactly(
                org.assertj.core.groups.Tuple.tuple("java", "BACKEND"));
    }

    @Test
    void javaPlusAFrontendTechnologyResolvesToThatFrontendKindInEitherOrder() {
        for (String[] pair : new String[][] {{"java", "javascript"}, {"javascript", "java"}}) {
            TechnologySelectionResponse answer = resolve(null, pair);

            assertThat(answer.status()).isEqualTo("RESOLVED");
            assertThat(answer.language()).isEqualTo(ProgrammingLanguage.JAVA);
            assertThat(answer.frontendKind()).isEqualTo(FrontendKind.JAVASCRIPT);
            assertThat(answer.executionFunction()).isNull();
            assertThat(answer.components()).extracting("technology", "role").containsExactly(
                    org.assertj.core.groups.Tuple.tuple("java", "BACKEND"),
                    org.assertj.core.groups.Tuple.tuple("javascript", "FRONTEND"));
        }
        assertThat(resolve(null, "java", "typescript").frontendKind()).isEqualTo(FrontendKind.TYPESCRIPT);
        assertThat(resolve(null, "angular", "java").frontendKind()).isEqualTo(FrontendKind.ANGULAR);
    }

    @Test
    void theAnswerIsAPureFunctionOfTheSetUnderEveryPermutationAndRepetition() {
        List<String> technologies = List.of("java", "angular");
        TechnologySelectionResponse reference = resolve(null, "java", "angular");

        for (List<String> permutation : List.of(List.of("angular", "java"), List.of("java", "angular", "java"),
                List.of(" angular", "java ", "angular"))) {
            assertThat(resolver.resolve(new TechnologySelectionRequest(permutation, null, null, null)))
                    .isEqualTo(reference);
        }
        assertThat(reference.selection()).containsExactlyElementsOf(technologies);
    }

    @Test
    void everyPermutationOfEveryTwoAndThreeSetAnswersTheSame() {
        List<String> all = List.of("java", "javascript", "typescript", "angular", "csharp", "sql-query");
        for (int mask = 1; mask < 1 << all.size(); mask++) {
            List<String> set = new ArrayList<>();
            for (int bit = 0; bit < all.size(); bit++) {
                if ((mask & 1 << bit) != 0) {
                    set.add(all.get(bit));
                }
            }
            TechnologySelectionResponse forward = resolver.resolve(
                    new TechnologySelectionRequest(set, null, null, null));
            Collections.reverse(set);
            TechnologySelectionResponse backward = resolver.resolve(
                    new TechnologySelectionRequest(set, null, null, null));
            assertThat(backward).as("set %s", set).isEqualTo(forward);
        }
    }

    @Test
    void javaScriptAloneAsksWhichFunctionInsteadOfGuessing() {
        TechnologySelectionResponse answer = resolve(null, "javascript");

        assertThat(answer.status()).isEqualTo("NEEDS_CLARIFICATION");
        assertThat(answer.language()).isNull();
        assertThat(answer.questions()).singleElement().satisfies(question -> {
            assertThat(question.id()).isEqualTo("execution_function");
            assertThat(question.technologies()).containsExactly("javascript");
            assertThat(question.options()).containsExactly("BACKEND", "FRONTEND");
        });
    }

    @Test
    void javaScriptAloneWithAFunctionResolvesToThatFunction() {
        for (ExecutionFunction function : ExecutionFunction.values()) {
            TechnologySelectionResponse answer = resolve(function, "javascript");

            assertThat(answer.status()).isEqualTo("RESOLVED");
            assertThat(answer.language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
            assertThat(answer.frontendKind()).isEqualTo(FrontendKind.NONE);
            assertThat(answer.executionFunction()).isEqualTo(function);
            assertThat(answer.compositionVersion()).isEqualTo(1);
            assertThat(answer.components()).extracting("role").containsExactly(function.name());
        }
    }

    @Test
    void javaScriptWithAFixedFrontendIsAJavaScriptBackendThatIsNotSupportedYet() {
        for (String frontend : List.of("angular", "typescript")) {
            TechnologySelectionResponse answer = resolve(null, "javascript", frontend);

            assertThat(answer.status()).isEqualTo("UNSUPPORTED");
            assertThat(answer.unsupportedReason()).isEqualTo("js_backend_with_frontend_not_supported");
            assertThat(answer.language()).isNull();
        }
    }

    @Test
    void twoFrontendsAreRefusedWithOrWithoutJava() {
        assertThat(resolve(null, "java", "angular", "typescript").unsupportedReason())
                .isEqualTo("single_frontend_only");
        assertThat(resolve(null, "angular", "typescript").unsupportedReason()).isEqualTo("single_frontend_only");
        assertThat(resolve(null, "javascript", "typescript", "angular").unsupportedReason())
                .isEqualTo("single_frontend_only");
    }

    @Test
    void angularAloneAsksForABackendAndTypeScriptAloneIsStandalone() {
        TechnologySelectionResponse angular = resolve(null, "angular");
        assertThat(angular.status()).isEqualTo("NEEDS_CLARIFICATION");
        assertThat(angular.questions()).singleElement().satisfies(question -> {
            assertThat(question.id()).isEqualTo("backend");
            assertThat(question.options()).containsExactly("java", "csharp");
        });

        TechnologySelectionResponse typescript = resolve(null, "typescript");
        assertThat(typescript.status()).isEqualTo("RESOLVED");
        assertThat(typescript.language()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
        assertThat(typescript.executionFunction()).isNull();
    }

    @Test
    void csharpComposesWithAFrontendAndSqlQueryStaysStandalone() {
        for (String frontend : List.of("javascript", "typescript", "angular")) {
            TechnologySelectionResponse pair = resolve(null, "csharp", frontend);
            assertThat(pair.status())
                    .as("%s -> %s / %s", frontend, pair.unsupportedReason(), pair.message())
                    .isEqualTo("RESOLVED");
            assertThat(pair.language()).isEqualTo(ProgrammingLanguage.CSHARP);
            assertThat(pair.frontendKind()).isNotEqualTo(FrontendKind.NONE);
        }
        assertThat(resolve(null, "csharp", "java").unsupportedReason()).isEqualTo("single_backend_only");
        assertThat(resolve(null, "csharp", "angular", "typescript").unsupportedReason())
                .isEqualTo("single_frontend_only");
        for (String other : List.of("java", "javascript", "typescript", "angular")) {
            assertThat(resolve(null, "sql-query", other).unsupportedReason()).isEqualTo("sql_query_is_distinct");
        }
        TechnologySelectionResponse sql = resolve(null, "sql-query");
        assertThat(sql.status()).isEqualTo("RESOLVED");
        assertThat(sql.language()).isEqualTo(ProgrammingLanguage.SQL);
        assertThat(sql.frontendKind()).isEqualTo(FrontendKind.NONE);
    }

    @Test
    void aFunctionOnAnythingButStandaloneJavaScriptIsRefusedNotIgnored() {
        assertThat(resolve(ExecutionFunction.BACKEND, "java").unsupportedReason())
                .isEqualTo("execution_function_not_applicable");
        assertThat(resolve(ExecutionFunction.FRONTEND, "java", "javascript").unsupportedReason())
                .isEqualTo("execution_function_not_applicable");
        assertThat(resolve(ExecutionFunction.BACKEND, "typescript").unsupportedReason())
                .isEqualTo("execution_function_not_applicable");
    }

    @Test
    void anUnavailableTechnologyIsReportedWithItsCatalogReason() {
        TechnologySelectionResolver off = resolverOver(new MockEnvironment(), false);

        TechnologySelectionResponse javascript = off.resolve(new TechnologySelectionRequest(List.of("javascript"),
                ExecutionFunction.BACKEND, null, null));
        assertThat(javascript.status()).isEqualTo("UNSUPPORTED");
        assertThat(javascript.unsupportedReason()).isEqualTo("technology_unavailable");
        assertThat(javascript.message()).startsWith("javascript:");
        assertThat(off.resolve(new TechnologySelectionRequest(List.of("sql-query"), null, null, null))
                .unsupportedReason()).isEqualTo("combination_unavailable");
        assertThat(off.resolve(new TechnologySelectionRequest(List.of("java"), null, null, null)).status())
                .isEqualTo("RESOLVED");
    }

    @Test
    void aCombinationCreationWouldRefuseIsUnsupportedEvenWhenEveryTechnologyIsAvailable() {
        MockEnvironment onlyJs = new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.java.frontend.javascript.base-template-repository", "org/java-js");
        TechnologySelectionResolver partial = resolverOver(onlyJs, false);

        assertThat(partial.resolve(new TechnologySelectionRequest(List.of("java", "javascript"), null, null, null))
                .status()).isEqualTo("RESOLVED");
        TechnologySelectionResponse angular = partial.resolve(
                new TechnologySelectionRequest(List.of("java", "angular"), null, null, null));
        assertThat(angular.status()).isEqualTo("UNSUPPORTED");
        assertThat(angular.unsupportedReason()).isIn("technology_unavailable", "combination_unavailable");
    }

    @Test
    void theChallengeTypeSelectsTheTypeThatIsAnsweredFor() {
        TechnologySelectionResponse bugFixing = resolver.resolve(new TechnologySelectionRequest(
                List.of("javascript"), ExecutionFunction.BACKEND, ChallengeType.BUG_FIXING, null));

        assertThat(bugFixing.status()).isEqualTo("UNSUPPORTED");
        assertThat(bugFixing.unsupportedReason()).isEqualTo("combination_unavailable");
    }

    @Test
    void aRefactoringChallengeNeverResolvesWithAFrontend() {
        TechnologySelectionResponse refactoring = resolver.resolve(new TechnologySelectionRequest(
                List.of("java", "angular"), null, ChallengeType.REFACTORING, null));

        assertThat(refactoring.status()).isEqualTo("UNSUPPORTED");
        assertThat(refactoring.unsupportedReason()).isEqualTo("combination_unavailable");
        assertThat(refactoring.message()).contains("The challenge type REFACTORING does not accept a frontend_kind");
    }

    @Test
    void aCodeInlineChallengeIsWrittenInOneStandaloneLanguage() {
        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            TechnologySelectionResponse java = resolver.resolve(new TechnologySelectionRequest(
                    List.of("java"), null, type, null));
            assertThat(java.status()).isEqualTo("RESOLVED");
            assertThat(java.frontendKind()).isEqualTo(FrontendKind.NONE);

            for (List<String> selection : List.of(List.of("java", "angular"), List.of("java", "typescript"),
                    List.of("java", "h2"), List.of("angular"), List.of("h2"))) {
                TechnologySelectionResponse answer = resolver.resolve(new TechnologySelectionRequest(
                        selection, null, type, null));

                assertThat(answer.status()).as("%s %s", type, selection).isEqualTo("UNSUPPORTED");
                assertThat(answer.unsupportedReason()).isEqualTo("inline_single_technology_only");
                assertThat(answer.language()).isNull();
            }
        }
    }

    @Test
    void sqlUnderACodeInlineTypeIsTheLanguageOfTheFileAndKeepsTheType() {
        PracticalTechnologyCatalogService catalog = mock(PracticalTechnologyCatalogService.class);
        TechnologySelectionResolver judged = new TechnologySelectionResolver(catalog);

        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            TechnologySelectionResponse answer = judged.resolve(new TechnologySelectionRequest(
                    List.of("sql-query"), null, type, null));

            assertThat(answer.status()).isEqualTo("RESOLVED");
            assertThat(answer.language()).isEqualTo(ProgrammingLanguage.SQL);
            verify(catalog).combinationProblem(type, ProgrammingLanguage.SQL, FrontendKind.NONE, (String) null);
        }
        judged.resolve(new TechnologySelectionRequest(List.of("sql-query"), null,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, null));
        verify(catalog).combinationProblem(ChallengeType.SQL_QUERY, ProgrammingLanguage.SQL, FrontendKind.NONE,
                (String) null);
    }

    @Test
    void javaScriptUnderACodeInlineTypeNeverAsksHowItExecutes() {
        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            TechnologySelectionResponse answer = resolver.resolve(new TechnologySelectionRequest(
                    List.of("javascript"), null, type, null));

            assertThat(answer.status()).isEqualTo("RESOLVED");
            assertThat(answer.questions()).isNullOrEmpty();
            assertThat(answer.language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
            assertThat(answer.executionFunction()).isNull();
            TechnologySelectionResponse withFunction = resolver.resolve(new TechnologySelectionRequest(
                    List.of("javascript"), ExecutionFunction.BACKEND, type, null));
            assertThat(withFunction.unsupportedReason()).isEqualTo("execution_function_not_applicable");
            assertThat(withFunction.message()).contains(type.name(), "never run");
        }
        assertThat(resolve(null, "javascript").status()).isEqualTo("NEEDS_CLARIFICATION");
    }

    @Test
    void javaScriptUnderVpcrNeverAsksHowItExecutes() {
        TechnologySelectionResponse answer = resolver.resolve(new TechnologySelectionRequest(
                List.of("javascript"), null, ChallengeType.VIRTUAL_PEER_CODE_REVIEW, null));

        assertThat(answer.status()).isEqualTo("RESOLVED");
        assertThat(answer.questions()).isNullOrEmpty();
        assertThat(answer.language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
        assertThat(answer.executionFunction()).isNull();
        assertThat(answer.compositionVersion()).isEqualTo(1);

        TechnologySelectionResponse withFunction = resolver.resolve(new TechnologySelectionRequest(
                List.of("javascript"), ExecutionFunction.BACKEND, ChallengeType.VIRTUAL_PEER_CODE_REVIEW, null));
        assertThat(withFunction.unsupportedReason()).isEqualTo("execution_function_not_applicable");
        assertThat(withFunction.message()).contains("never run");
    }

    @Test
    void sqlTogetherWithAnotherTechnologyIsStillRefusedUnderACodeInlineType() {
        TechnologySelectionResponse answer = resolver.resolve(new TechnologySelectionRequest(
                List.of("sql-query", "java"), null, ChallengeType.BUG_HUNTING, null));

        assertThat(answer.unsupportedReason()).isEqualTo("inline_single_technology_only");
    }

    @Test
    void theInlineRuleLeavesTheOtherTypesCombinable() {
        TechnologySelectionResponse algorithms = resolver.resolve(new TechnologySelectionRequest(
                List.of("java", "angular"), null, ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, null));

        assertThat(algorithms.status()).isEqualTo("RESOLVED");
        assertThat(algorithms.frontendKind()).isEqualTo(FrontendKind.ANGULAR);
    }

    @Test
    void unknownEmptyAndBlankSelectionsAreClearErrorsNotAnswers() {
        assertThatThrownBy(() -> resolve(null, "java", "cobol", "fortran")).isInstanceOfSatisfying(
                CompositionException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(PracticalErrorCode.TECHNOLOGY_UNKNOWN);
                    assertThat(failure.getMessage()).contains("cobol", "fortran");
                });
        assertThatThrownBy(() -> resolver.resolve(new TechnologySelectionRequest(List.of(), null, null, null)))
                .isInstanceOfSatisfying(CompositionException.class, failure -> assertThat(failure.code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_INVALID));
        assertThatThrownBy(() -> resolver.resolve(new TechnologySelectionRequest(null, null, null, null)))
                .isInstanceOf(CompositionException.class);
        assertThatThrownBy(() -> resolve(null, "java", " "))
                .isInstanceOfSatisfying(CompositionException.class, failure -> assertThat(failure.code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_INVALID));
    }

    @Test
    void h2IsRefusedAsUnavailableWhileNoVerifiedJavaH2TemplateExists() {
        for (String[] selection : new String[][] {{"java", "h2"}, {"h2", "java", "angular"}}) {
            TechnologySelectionResponse answer = resolve(null, selection);

            assertThat(answer.status()).isEqualTo("UNSUPPORTED");
            assertThat(answer.unsupportedReason()).isEqualTo("technology_unavailable");
            assertThat(answer.message()).startsWith("h2: ").contains("template");
            assertThat(answer.persistenceKind()).isNull();
        }
    }

    @Test
    void h2AloneAsksForTheBackendAndNeverResolvesWithoutJava() {
        TechnologySelectionResponse alone = resolve(null, "h2");

        assertThat(alone.status()).isEqualTo("NEEDS_CLARIFICATION");
        assertThat(alone.questions()).singleElement().satisfies(question -> {
            assertThat(question.id()).isEqualTo("backend");
            assertThat(question.options()).containsExactly("java");
        });
        assertThat(resolve(null, "h2", "angular").unsupportedReason()).isEqualTo("h2_requires_java");
        assertThat(resolve(null, "h2", "javascript").unsupportedReason()).isEqualTo("h2_requires_java");
    }

    @Test
    void h2PersistenceNeverMergesWithTheDistinctSqlQueryChallengeOrCSharp() {
        assertThat(resolve(null, "sql-query", "h2").unsupportedReason()).isEqualTo("sql_query_is_distinct");
        assertThat(resolve(null, "csharp", "h2").unsupportedReason()).isEqualTo("h2_requires_java");
        assertThat(resolve(null, "sql-query").persistenceKind()).isNull();
    }

    @Test
    void anUnknownCompositionVersionIsAClearError() {
        assertThatThrownBy(() -> resolver.resolve(new TechnologySelectionRequest(List.of("java"), null, null, 2)))
                .isInstanceOfSatisfying(CompositionException.class, failure -> assertThat(failure.code())
                        .isEqualTo(PracticalErrorCode.COMPOSITION_VERSION_UNSUPPORTED));
    }
}
