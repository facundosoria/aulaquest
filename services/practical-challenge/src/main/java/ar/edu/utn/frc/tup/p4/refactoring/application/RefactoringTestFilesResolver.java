package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Resolves the hidden tests of a refactoring challenge without changing the
 * global instructor-test provider. The challenge language and its layout
 * decide which files are executable.
 */
@Component
@RequiredArgsConstructor
public class RefactoringTestFilesResolver {

    /** Reads the tests of a language through the existing provider. */
    private final InstructorTestFilesProvider provider;

    /** Resolves the layout of the challenge language; null in unit-built instances. */
    private final ToolchainRegistry toolchains;

    /**
     * Reads the pinned hidden tests of a refactoring challenge.
     * @param challenge refactoring challenge
     * @param templateSha pinned template commit
     * @param testsSha pinned tests commit
     * @return executable tests, never empty
     * @throws EngineInputNotFoundException when the resolved suite is empty
     */
    public List<FileContent> pinnedTests(PracticalChallengeEntity challenge, String templateSha, String testsSha) {
        ProgrammingLanguage language = languageOf(challenge);
        ProjectLayout layout = toolchains == null ? JavaProjectLayout.INSTANCE
                : toolchains.layoutOf(language.templateLanguage());
        List<FileContent> tests = provider.fetchPinnedTestFiles(challenge.getId(), templateSha, testsSha, language,
                layout);
        if (tests.isEmpty()) {
            throw new EngineInputNotFoundException("Challenge tests", challenge.getId());
        }
        return tests;
    }

    private static ProgrammingLanguage languageOf(PracticalChallengeEntity challenge) {
        if (challenge == null || challenge.getChallengeType() == null
                || challenge.getChallengeType().getProfile() == null
                || challenge.getChallengeType().getProfile().getLanguage() == null) {
            return ProgrammingLanguage.JAVA;
        }
        return ProgrammingLanguage.fromStoredName(
                challenge.getChallengeType().getProfile().getLanguage().getName()).orElse(ProgrammingLanguage.JAVA);
    }
}
