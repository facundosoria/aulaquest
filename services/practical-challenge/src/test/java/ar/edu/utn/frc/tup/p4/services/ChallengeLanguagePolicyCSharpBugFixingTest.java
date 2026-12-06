package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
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
 * C# bug fixing is the console project only, behind its own switch, and it still needs the Sandbox in kafka mode and a
 * profile agreed with it, like the other C# types.
 */
class ChallengeLanguagePolicyCSharpBugFixingTest {

    private static final String SWITCH = ChallengeLanguagePolicy.BUG_FIXING_CSHARP_PROPERTY;

    private static ChallengeLanguagePolicy policy(String bugFixingSwitch, String sandboxMode, String profile) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", profile)
                .withProperty("app.engine.sandbox.mode", sandboxMode);
        if (bugFixingSwitch != null) {
            environment.setProperty(SWITCH, bugFixingSwitch);
        }
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()), ToolchainProperties.from(environment));
        return new ChallengeLanguagePolicy(registry, SqlFeature.disabled(), environment);
    }

    private static ChallengeLanguagePolicy on() {
        return policy("true", "kafka", "dotnet10-mstest");
    }

    @Test
    void bugFixingIsRefusedInCSharpUntilItsSwitchIsOn() {
        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> policy(null, "kafka", "dotnet10-mstest")
                        .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP));

        assertThat(failure.getMessage()).contains("ALGORITHMS_WITH_AUTOMATIC_TESTS, BUG_HUNTING and CODE_COMPLETION")
                .doesNotContain("BUG_FIXING");
        assertThrows(UnsupportedLanguageException.class, () -> policy("false", "kafka", "dotnet10-mstest")
                .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP));
    }

    @Test
    void bugFixingIsCreatableInCSharpWhenTheSwitchIsOn() {
        assertDoesNotThrow(() -> on().requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP));
        assertThat(on().creatableTypes(ProgrammingLanguage.CSHARP)).contains(ChallengeType.BUG_FIXING)
                .doesNotContain(ChallengeType.REFACTORING);
    }

    @Test
    void theSwitchOffKeepsBugFixingOutOfTheTypesOfCSharp() {
        assertThat(policy(null, "kafka", "dotnet10-mstest").creatableTypes(ProgrammingLanguage.CSHARP))
                .doesNotContain(ChallengeType.BUG_FIXING);
    }

    @Test
    void theSwitchStillNeedsTheSandboxInKafkaModeAndAnAgreedProfile() {
        UnsupportedLanguageException local = assertThrows(UnsupportedLanguageException.class,
                () -> policy("true", "local", "dotnet10-mstest")
                        .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP));
        assertThat(local.getMessage()).contains("app.engine.sandbox.mode=kafka");

        UnsupportedLanguageException proposed = assertThrows(UnsupportedLanguageException.class,
                () -> policy("true", "kafka", "dotnet10-mstest-proposed")
                        .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP));
        assertThat(proposed.getMessage()).contains("sandbox-profile-id");
    }

    @Test
    void theSwitchDoesNotOpenAnyOtherTypeOfCSharp() {
        assertThrows(UnsupportedLanguageException.class,
                () -> on().requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.CSHARP));
        assertThrows(UnsupportedLanguageException.class,
                () -> on().requireCreatable(ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING,
                        ProgrammingLanguage.CSHARP));
        assertDoesNotThrow(() -> on().requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.CSHARP));
    }

    @Test
    void theSwitchDoesNotChangeJava() {
        assertDoesNotThrow(() -> on().requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA));
        assertDoesNotThrow(() -> on().requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA));
    }

    @Test
    void csharpBugFixingTakesNeitherAFrontendNorAWebStack() {
        assertThat(on().consoleScopeProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, false)).isEmpty();
        assertThat(on().consoleScopeProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP, null, false))
                .isEmpty();
        for (FrontendKind frontend : List.of(FrontendKind.ANGULAR, FrontendKind.TYPESCRIPT,
                FrontendKind.JAVASCRIPT)) {
            assertThat(on().consoleScopeProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP, frontend,
                    false)).hasValueSatisfying(reason -> assertThat(reason).contains("no frontend"));
        }
        assertThat(on().consoleScopeProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP,
                FrontendKind.NONE, true)).hasValueSatisfying(reason -> assertThat(reason).contains("no web stack"));
    }

    @Test
    void theConsoleScopeOnlyJudgesCSharpBugFixing() {
        assertThat(on().consoleScopeProblem(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR, true)).isEmpty();
        assertThat(on().consoleScopeProblem(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.CSHARP, FrontendKind.ANGULAR, true)).isEmpty();
    }
}
