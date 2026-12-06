package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rules that decide whether a challenge can be created in a language.
 */
class ChallengeLanguagePolicyTest {

    @Test
    void csharpCreationReportsMissingSandboxModeAtUseTime() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "dotnet10-mstest");
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new CSharpToolchainModule()), ToolchainProperties.from(environment));
        @SuppressWarnings("unchecked")
        ObjectProvider<SqlFeature> provider = org.mockito.Mockito.mock(ObjectProvider.class);
        ChallengeLanguagePolicy policy = new ChallengeLanguagePolicy(registry, provider, environment);

        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                        ProgrammingLanguage.CSHARP));
        assertTrue(failure.getMessage().contains("app.engine.sandbox.mode=kafka"));
    }

    private static ChallengeLanguagePolicy policy(boolean javascriptOn) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", String.valueOf(javascriptOn));
        return new ChallengeLanguagePolicy(new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new JavaScriptToolchainModule()),
                ToolchainProperties.from(environment)));
    }

    @Test
    void javaIsCreatableForEveryTypeIncludingTheInlineOnes() {
        ChallengeLanguagePolicy policy = policy(false);

        for (ChallengeType type : ChallengeType.values()) {
            if (type == ChallengeType.SQL_QUERY) {
                continue;
            }
            assertDoesNotThrow(() -> policy.requireCreatable(type, ProgrammingLanguage.JAVA));
        }
    }

    @Test
    void aDisabledLanguageIsRejectedWithTheServedOnes() {
        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> policy(false).requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                        ProgrammingLanguage.JAVASCRIPT));

        assertEquals("JAVASCRIPT", failure.getLanguage());
        assertEquals(List.of("JAVA"), failure.getEnabledLanguages());
    }

    @Test
    void anEnabledLanguageIsCreatableForTheNonInlineTypes() {
        assertDoesNotThrow(() -> policy(true).requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void codeInlineTypesAreCreatableInAnyEnabledLanguage() {
        ChallengeLanguagePolicy policy = policy(true);

        assertDoesNotThrow(() -> policy.requireCreatable(ChallengeType.BUG_HUNTING, ProgrammingLanguage.JAVASCRIPT));
        assertDoesNotThrow(() -> policy.requireCreatable(ChallengeType.CODE_COMPLETION,
                ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void codeInlineTypesStillNeedTheLanguageSwitchedOn() {
        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> policy(false).requireCreatable(ChallengeType.BUG_HUNTING, ProgrammingLanguage.JAVASCRIPT));

        assertEquals(List.of("JAVA"), failure.getEnabledLanguages());
    }

    @Test
    void bugFixingIsJavaOnlyWhenNoOtherToolchainIsOn() {
        assertDoesNotThrow(() -> policy(false).requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA));
        assertThrows(UnsupportedLanguageException.class,
                () -> policy(false).requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVASCRIPT));
        assertThrows(UnsupportedLanguageException.class,
                () -> policy(false).requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.TYPESCRIPT));
    }

    private static ChallengeLanguagePolicy withTypeScript(String bugFixingJavascript) {
        return withTypeScript(bugFixingJavascript, "kafka", null);
    }

    private static ChallengeLanguagePolicy withTypeScript(String bugFixingJavascript, String sandboxMode,
            String localNodeRunner) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true")
                .withProperty("app.toolchain.typescript.enabled", "true")
                .withProperty("app.engine.sandbox.mode", sandboxMode);
        if (localNodeRunner != null) {
            environment.withProperty("app.engine.local-node-runner.enabled", localNodeRunner);
        }
        if (bugFixingJavascript != null) {
            environment.withProperty(ChallengeLanguagePolicy.BUG_FIXING_JAVASCRIPT_PROPERTY, bugFixingJavascript);
        }
        return new ChallengeLanguagePolicy(new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()),
                ToolchainProperties.from(environment)), SqlFeature.disabled(), environment);
    }

    private static ChallengeLanguagePolicy csharpPolicy(String sandboxMode, String profile) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", profile)
                .withProperty("app.engine.sandbox.mode", sandboxMode);
        ToolchainRegistry registry = new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()),
                ToolchainProperties.from(environment));
        return new ChallengeLanguagePolicy(registry, SqlFeature.disabled(), environment);
    }

    @Test
    void bugFixingIsCreatableInTypeScriptWhenItsToolchainIsOn() {
        assertDoesNotThrow(() -> withTypeScript(null).requireCreatable(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.TYPESCRIPT));
    }

    @Test
    void bugFixingStaysOffInJavaScriptEvenWithItsToolchainOn() {
        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> withTypeScript(null).requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVASCRIPT));

        assertEquals(List.of("JAVA", "TYPESCRIPT"), failure.getEnabledLanguages());
    }

    @Test
    void bugFixingTurnsOnInJavaScriptWithItsOwnSwitch() {
        assertDoesNotThrow(() -> withTypeScript("true").requireCreatable(ChallengeType.BUG_FIXING,
                ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void refactoringIsCreatableInTypeScriptOnceItsAnalyzerIsWired() {
        ChallengeLanguagePolicy policy = withTypeScript(null);

        assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.TYPESCRIPT));

        policy.setRefactoringStaticAnalysis(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                List.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer.typeScript())));

        assertDoesNotThrow(() -> policy.requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.TYPESCRIPT));
        assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void typeScriptBugFixingAndRefactoringNeedTheSandboxInKafkaMode() {
        ChallengeLanguagePolicy local = withTypeScript(null, "local", null);
        local.setRefactoringStaticAnalysis(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                List.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer.typeScript())));

        for (ChallengeType type : List.of(ChallengeType.BUG_FIXING, ChallengeType.REFACTORING)) {
            UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                    () -> local.requireCreatable(type, ProgrammingLanguage.TYPESCRIPT));
            assertTrue(failure.getMessage().contains("app.engine.sandbox.mode=kafka"));
            assertEquals(false, local.allows(type, ProgrammingLanguage.TYPESCRIPT));
        }
        // What does not run the tests of an exercise stays creatable, and Java keeps its local runner.
        assertDoesNotThrow(() -> local.requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.TYPESCRIPT));
        assertDoesNotThrow(() -> local.requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA));
    }

    @Test
    void javascriptBugFixingNeedsTheSandboxUnlessTheLocalNodeRunnerIsOn() {
        assertThrows(UnsupportedLanguageException.class, () -> withTypeScript("true", "local", null)
                .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVASCRIPT));
        assertDoesNotThrow(() -> withTypeScript("true", "local", "true")
                .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVASCRIPT));
        // The local Node runner does not run TypeScript.
        assertThrows(UnsupportedLanguageException.class, () -> withTypeScript("true", "local", "true")
                .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.TYPESCRIPT));
    }

    @Test
    void creatableTypesAgreesWithTheCreationRule() {
        ChallengeLanguagePolicy kafka = withTypeScript(null);
        kafka.setRefactoringStaticAnalysis(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                List.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer.typeScript())));

        assertEquals(List.of(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ChallengeType.BUG_FIXING,
                ChallengeType.REFACTORING, ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION,
                ChallengeType.VIRTUAL_PEER_CODE_REVIEW),
                kafka.creatableTypes(ProgrammingLanguage.TYPESCRIPT));
        assertEquals(List.of(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ChallengeType.BUG_HUNTING,
                ChallengeType.CODE_COMPLETION, ChallengeType.VIRTUAL_PEER_CODE_REVIEW),
                withTypeScript(null, "local", null).creatableTypes(ProgrammingLanguage.TYPESCRIPT));
        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.TYPESCRIPT,
                ProgrammingLanguage.JAVASCRIPT)) {
            for (ChallengeType type : List.of(ChallengeType.BUG_FIXING, ChallengeType.REFACTORING)) {
                assertEquals(kafka.allows(type, language), kafka.creatableTypes(language).contains(type));
            }
        }
    }

    @Test
    void bugFixingStaysRefusedInCSharpAndSql() {
        assertThrows(UnsupportedLanguageException.class, () -> withTypeScript("true")
                .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.CSHARP));
        assertThrows(UnsupportedLanguageException.class, () -> withTypeScript("true")
                .requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.SQL));
    }

    @Test
    void refactoringIsJavaOnly() {
        assertDoesNotThrow(() -> policy(false).requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA));
        assertThrows(UnsupportedLanguageException.class,
                () -> policy(false).requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.JAVASCRIPT));
        assertThrows(UnsupportedLanguageException.class,
                () -> policy(false).requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.TYPESCRIPT));
    }

    @Test
    void javascriptRefactoringIsCreatableOnlyWithItsAnalyzer() {
        ChallengeLanguagePolicy policy = policy(true);
        policy.setRefactoringStaticAnalysis(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                List.of(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer())));

        assertDoesNotThrow(() -> policy.requireCreatable(ChallengeType.REFACTORING, ProgrammingLanguage.JAVASCRIPT));
        assertEquals(List.of(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ChallengeType.REFACTORING,
                ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION, ChallengeType.VIRTUAL_PEER_CODE_REVIEW),
                policy.creatableTypes(ProgrammingLanguage.JAVASCRIPT));
    }

    @Test
    void virtualPeerCodeReviewIsCreatableInEveryEnabledLanguage() {
        assertDoesNotThrow(() -> policy(true).requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                ProgrammingLanguage.JAVA));
        assertDoesNotThrow(() -> policy(true).requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                ProgrammingLanguage.JAVASCRIPT));
        assertThat(policy(true).creatableTypes(ProgrammingLanguage.JAVA))
                .contains(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        assertThat(policy(true).creatableTypes(ProgrammingLanguage.JAVASCRIPT))
                .contains(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
    }

    @Test
    void virtualPeerCodeReviewNeedsItsLanguageSwitchedOn() {
        assertThrows(UnsupportedLanguageException.class,
                () -> policy(false).requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                        ProgrammingLanguage.JAVASCRIPT));
        assertThat(policy(false).creatableTypes(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
    }

    @Test
    void virtualPeerCodeReviewIsCreatableInTypeScript() {
        assertDoesNotThrow(() -> withTypeScript(null).requireCreatable(
                ChallengeType.VIRTUAL_PEER_CODE_REVIEW, ProgrammingLanguage.TYPESCRIPT));
        assertThat(withTypeScript(null).creatableTypes(ProgrammingLanguage.TYPESCRIPT))
                .contains(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
    }

    @Test
    void csharpVpcrDoesNotNeedTheSandbox() {
        ChallengeLanguagePolicy policy = csharpPolicy("local", "dotnet10-mstest");

        assertDoesNotThrow(() -> policy.requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                ProgrammingLanguage.CSHARP));
        assertThat(policy.creatableTypes(ProgrammingLanguage.CSHARP))
                .contains(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
    }

    @Test
    void sqlVpcrIsCreatableWhileTheSqlSwitchIsOn() {
        assertDoesNotThrow(() -> policyWithSql(true).requireCreatable(
                ChallengeType.VIRTUAL_PEER_CODE_REVIEW, ProgrammingLanguage.SQL));
        assertThat(policyWithSql(true).creatableTypes(ProgrammingLanguage.SQL))
                .contains(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        assertThrows(UnsupportedLanguageException.class,
                () -> policyWithSql(false).requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                        ProgrammingLanguage.SQL));
    }

    @Test
    void everyEnabledLanguageListsTheCodeInlineTypes() {
        assertEquals(List.of(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ChallengeType.BUG_HUNTING,
                ChallengeType.CODE_COMPLETION, ChallengeType.VIRTUAL_PEER_CODE_REVIEW),
                policy(true).creatableTypes(ProgrammingLanguage.JAVASCRIPT));
        assertEquals(List.of(), policy(false).creatableTypes(ProgrammingLanguage.JAVASCRIPT));
        assertEquals(List.of(ChallengeType.SQL_QUERY, ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION,
                ChallengeType.VIRTUAL_PEER_CODE_REVIEW),
                policyWithSql(true).creatableTypes(ProgrammingLanguage.SQL));
        assertEquals(List.of(), policyWithSql(false).creatableTypes(ProgrammingLanguage.SQL));
    }

    private static ChallengeLanguagePolicy policyWithSql(boolean sqlOn) {
        SqlProperties properties = new SqlProperties(sqlOn, 4, 16, 5000, 3000, 10_000, 300, 512, 200, 1000, 20_000, 1000,
                30, 8, 2);
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()));
        @SuppressWarnings("unchecked")
        ObjectProvider<SqlFeature> provider = org.mockito.Mockito.mock(ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new SqlFeature(properties, registry));
        return new ChallengeLanguagePolicy(registry, provider);
    }

    @Test
    void sqlQueryIsCreatableInSqlOnlyWhileTheSwitchIsOn() {
        assertDoesNotThrow(() -> policyWithSql(true).requireCreatable(ChallengeType.SQL_QUERY, ProgrammingLanguage.SQL));

        UnsupportedLanguageException off = assertThrows(UnsupportedLanguageException.class,
                () -> policyWithSql(false).requireCreatable(ChallengeType.SQL_QUERY, ProgrammingLanguage.SQL));
        assertEquals("SQL", off.getLanguage());
        assertEquals(List.of("JAVA"), off.getEnabledLanguages());
        assertTrue(off.getMessage().contains("not enabled"));
    }

    @Test
    void sqlQueryAndSqlBelongTogether() {
        ChallengeLanguagePolicy policy = policyWithSql(true);

        assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(ChallengeType.SQL_QUERY, ProgrammingLanguage.JAVA));
        assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.SQL));
        assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(ChallengeType.BUG_FIXING, ProgrammingLanguage.SQL));
        assertThrows(UnsupportedLanguageException.class, () -> policy.requireCreatable(ChallengeType.SQL_QUERY, null));
    }

    @Test
    void codeInlineTypesAreCreatableInSqlWhileTheSwitchIsOn() {
        assertDoesNotThrow(() -> policyWithSql(true).requireCreatable(ChallengeType.BUG_HUNTING,
                ProgrammingLanguage.SQL));
        assertDoesNotThrow(() -> policyWithSql(true).requireCreatable(ChallengeType.CODE_COMPLETION,
                ProgrammingLanguage.SQL));
        assertThrows(UnsupportedLanguageException.class,
                () -> policyWithSql(false).requireCreatable(ChallengeType.BUG_HUNTING, ProgrammingLanguage.SQL));
    }

    @Test
    void sqlStaysOffWhenTheModuleIsAbsent() {
        ChallengeLanguagePolicy bare = new ChallengeLanguagePolicy(
                new ToolchainRegistry(List.of(new JavaToolchainModule())));

        assertThrows(UnsupportedLanguageException.class,
                () -> bare.requireCreatable(ChallengeType.SQL_QUERY, ProgrammingLanguage.SQL));
    }

    @Test
    void architectureModelingIsJavaOnlyEvenWhenTheOtherLanguageIsOn() {
        ChallengeLanguagePolicy policy = policy(true);

        UnsupportedLanguageException failure = assertThrows(UnsupportedLanguageException.class,
                () -> policy.requireCreatable(ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING,
                        ProgrammingLanguage.JAVASCRIPT));

        assertTrue(failure.getMessage().contains("only available in JAVA"));
        assertEquals(List.of("JAVA"), failure.getEnabledLanguages());
    }
}
