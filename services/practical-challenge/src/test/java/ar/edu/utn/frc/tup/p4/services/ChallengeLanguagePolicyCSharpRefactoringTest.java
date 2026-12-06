package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.CSharpStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * C# refactoring is the console project only, behind a switch of its own: the bug-fixing switch does not open it, and
 * it still needs its analyzer, the Sandbox in kafka mode and a profile agreed with it.
 */
class ChallengeLanguagePolicyCSharpRefactoringTest {

    private static final String SWITCH = ChallengeLanguagePolicy.REFACTORING_CSHARP_PROPERTY;

    private static final RefactoringStaticAnalysis WITH_CSHARP =
            new RefactoringStaticAnalysis(List.of(new JavaStaticAnalyzer(), new CSharpStaticAnalyzer()));

    private static ChallengeLanguagePolicy policy(MockEnvironment switches, String sandboxMode, String profile,
            RefactoringStaticAnalysis analysis) {
        MockEnvironment environment = switches
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", profile)
                .withProperty("app.engine.sandbox.mode", sandboxMode);
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()), ToolchainProperties.from(environment));
        ChallengeLanguagePolicy policy = new ChallengeLanguagePolicy(registry, SqlFeature.disabled(), environment);
        policy.setRefactoringStaticAnalysis(analysis);
        return policy;
    }

    private static MockEnvironment refactoringOn() {
        return new MockEnvironment().withProperty(SWITCH, "true");
    }

    private static ChallengeLanguagePolicy on() {
        return policy(refactoringOn(), "kafka", "dotnet10-mstest", WITH_CSHARP);
    }

    private static void refused(ChallengeLanguagePolicy policy, ChallengeType type) {
        assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(type, ProgrammingLanguage.CSHARP));
    }

    @Test
    void refactoringIsRefusedInCSharpUntilItsSwitchIsOn() {
        ChallengeLanguagePolicy off = policy(new MockEnvironment(), "kafka", "dotnet10-mstest", WITH_CSHARP);

        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> off.requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP));

        assertThat(failure.getMessage()).doesNotContain("REFACTORING");
        assertThat(off.creatableTypes(ProgrammingLanguage.CSHARP)).doesNotContain(ChallengeType.REFACTORING);
        refused(policy(new MockEnvironment().withProperty(SWITCH, "false"), "kafka", "dotnet10-mstest", WITH_CSHARP),
                ChallengeType.REFACTORING);
    }

    @Test
    void refactoringIsCreatableInCSharpWhenTheSwitchIsOn() {
        assertDoesNotThrow(() -> on().requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP));
        assertThat(on().creatableTypes(ProgrammingLanguage.CSHARP)).contains(ChallengeType.REFACTORING);
    }

    @Test
    void eachSwitchOpensItsOwnTypeOnly() {
        ChallengeLanguagePolicy bugFixingOnly = policy(new MockEnvironment()
                .withProperty(ChallengeLanguagePolicy.BUG_FIXING_CSHARP_PROPERTY, "true"),
                "kafka", "dotnet10-mstest", WITH_CSHARP);

        refused(bugFixingOnly, ChallengeType.REFACTORING);
        assertThat(bugFixingOnly.creatableTypes(ProgrammingLanguage.CSHARP)).contains(ChallengeType.BUG_FIXING)
                .doesNotContain(ChallengeType.REFACTORING);
        refused(on(), ChallengeType.BUG_FIXING);
        assertThat(on().creatableTypes(ProgrammingLanguage.CSHARP)).contains(ChallengeType.REFACTORING)
                .doesNotContain(ChallengeType.BUG_FIXING);
    }

    @Test
    void theSwitchStillNeedsTheAnalyzer() {
        RefactoringStaticAnalysis javaOnly = new RefactoringStaticAnalysis(List.of(new JavaStaticAnalyzer()));

        refused(policy(refactoringOn(), "kafka", "dotnet10-mstest", javaOnly), ChallengeType.REFACTORING);
        refused(policy(refactoringOn(), "kafka", "dotnet10-mstest", null), ChallengeType.REFACTORING);
    }

    @Test
    void theSwitchStillNeedsTheSandboxInKafkaModeAndAnAgreedProfile() {
        UnsupportedLanguageException local = assertThrows(UnsupportedLanguageException.class,
                () -> policy(refactoringOn(), "local", "dotnet10-mstest", WITH_CSHARP)
                        .requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP));
        assertThat(local.getMessage()).contains("app.engine.sandbox.mode=kafka");

        UnsupportedLanguageException proposed = assertThrows(UnsupportedLanguageException.class,
                () -> policy(refactoringOn(), "kafka", "dotnet10-mstest-proposed", WITH_CSHARP)
                        .requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP));
        assertThat(proposed.getMessage()).contains("sandbox-profile-id");
    }

    @Test
    void theSwitchDoesNotChangeJavaNorTheOtherTypesOfCSharp() {
        assertDoesNotThrow(() -> on().requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA));
        assertDoesNotThrow(() -> on().requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.CSHARP));
        refused(on(), ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING);
    }

    @Test
    void csharpRefactoringTakesNeitherAFrontendNorAWebStack() {
        assertThat(on().consoleScopeProblem(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, false)).isEmpty();
        assertThat(on().consoleScopeProblem(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP,
                FrontendKind.ANGULAR, false))
                .hasValueSatisfying(reason -> assertThat(reason).contains("C# refactoring").contains("no frontend"));
        assertThat(on().consoleScopeProblem(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, true))
                .hasValueSatisfying(reason -> assertThat(reason).contains("C# refactoring").contains("no web stack"));
        assertThat(on().consoleScopeProblem(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA,
                FrontendKind.NONE, true)).isEmpty();
    }
}
