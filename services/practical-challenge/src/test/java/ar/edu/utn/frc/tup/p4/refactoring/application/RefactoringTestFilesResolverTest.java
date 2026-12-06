package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefactoringTestFilesResolverTest {

    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);

    @Mock
    private InstructorTestFilesProvider provider;

    private final ToolchainRegistry toolchains = new ToolchainRegistry(
            List.of(new JavaToolchainModule(), new JavaScriptToolchainModule(), new TypeScriptToolchainModule(),
                    new CSharpToolchainModule()), ToolchainProperties.allEnabled());

    @Test
    void resolvesPinnedJavaTestsWithTheChallengeLayout() {
        RefactoringTestFilesResolver resolver = new RefactoringTestFilesResolver(provider, toolchains);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1").build();
        FileContent test = FileContent.builder().path("tests/src/test/java/HiddenTest.java").content("class HiddenTest {}")
                .build();
        when(provider.fetchPinnedTestFiles("challenge-1", TEMPLATE, TESTS, ProgrammingLanguage.JAVA,
                JavaProjectLayout.INSTANCE)).thenReturn(List.of(test));

        assertThat(resolver.pinnedTests(challenge, TEMPLATE, TESTS)).containsExactly(test);
    }

    @Test
    void resolvesPinnedJavaScriptTestsWithItsLayout() {
        RefactoringTestFilesResolver resolver = new RefactoringTestFilesResolver(provider, toolchains);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-js")
                .challengeType(ChallengeTypeEntity.builder().id("javascript-refactoring-v1")
                        .profile(ProfileEntity.builder().language(LanguageEntity.builder().name("JAVASCRIPT").build())
                                .build()).build())
                .build();
        FileContent test = FileContent.builder().path("tests/hidden/index.test.js").content("test").build();
        when(provider.fetchPinnedTestFiles("challenge-js", TEMPLATE, TESTS, ProgrammingLanguage.JAVASCRIPT,
                JavaScriptProjectLayout.INSTANCE)).thenReturn(List.of(test));

        assertThat(resolver.pinnedTests(challenge, TEMPLATE, TESTS)).containsExactly(test);
    }

    @Test
    void resolvesPinnedTypeScriptTestsWithItsLayout() {
        RefactoringTestFilesResolver resolver = new RefactoringTestFilesResolver(provider, toolchains);
        PracticalChallengeEntity challenge = refactoringChallenge("challenge-ts", "TYPESCRIPT");
        FileContent test = FileContent.builder().path("tests/hidden/index.test.ts").content("test").build();
        when(provider.fetchPinnedTestFiles("challenge-ts", TEMPLATE, TESTS, ProgrammingLanguage.TYPESCRIPT,
                TypeScriptProjectLayout.INSTANCE)).thenReturn(List.of(test));

        assertThat(resolver.pinnedTests(challenge, TEMPLATE, TESTS)).containsExactly(test);
    }

    @Test
    void resolvesPinnedCSharpTestsWithItsLayout() {
        RefactoringTestFilesResolver resolver = new RefactoringTestFilesResolver(provider, toolchains);
        PracticalChallengeEntity challenge = refactoringChallenge("challenge-cs", "CSHARP");
        FileContent test = FileContent.builder().path("tests/hidden/AdditionTests.cs").content("test").build();
        when(provider.fetchPinnedTestFiles("challenge-cs", TEMPLATE, TESTS, ProgrammingLanguage.CSHARP,
                CSharpProjectLayout.INSTANCE)).thenReturn(List.of(test));

        assertThat(resolver.pinnedTests(challenge, TEMPLATE, TESTS)).containsExactly(test);
    }

    @Test
    void failsClosedWhenTheResolvedSuiteIsEmpty() {
        RefactoringTestFilesResolver resolver = new RefactoringTestFilesResolver(provider, toolchains);
        when(provider.fetchPinnedTestFiles(anyString(), anyString(), anyString(), any(), any()))
                .thenReturn(List.of());

        assertThatThrownBy(() -> resolver.pinnedTests(PracticalChallengeEntity.builder().id("challenge-1").build(),
                TEMPLATE, TESTS)).isInstanceOf(EngineInputNotFoundException.class);
    }

    private static PracticalChallengeEntity refactoringChallenge(String id, String language) {
        return PracticalChallengeEntity.builder().id(id)
                .challengeType(ChallengeTypeEntity.builder().id(language.toLowerCase() + "-refactoring-v1")
                        .profile(ProfileEntity.builder().language(LanguageEntity.builder().name(language).build())
                                .build()).build())
                .build();
    }
}
