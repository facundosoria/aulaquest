package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyParser;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyValidator;
import ar.edu.utn.frc.tup.p4.inline.domain.InvalidAnswerKeyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Completeness rule of the template of an inline challenge (bug hunting and
 * code completion). It needs the README, the source the student reads and a
 * valid answer key on the hidden branch; neither Maven nor hidden tests.
 */
@SuppressWarnings("PMD.CommentSize")
final class InlineTemplateContent {

    /**
     * Separator between the key path and one of its problems.
     */
    private static final String PROBLEM_SEPARATOR = ": ";

    private InlineTemplateContent() {
    }

    /**
     * Lists the missing pieces and answer key problems of an inline template.
     * @param editorRoot the configured editor root
     * @param mainFiles the files of the main branch
     * @param hiddenFiles the files of the hidden tests branch
     * @param type the inline challenge type
     * @param layout the slots of the challenge language: its readme, and its main
     *        source, the code the student reads when the answer key names none
     * @return the missing pieces and key problems, empty when complete
     */
    static List<String> missing(String editorRoot, List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles,
            ChallengeType type, ProjectLayout layout) {
        // Every problem of the answer key is reported prefixed with the key path.
        List<String> missing = new ArrayList<>();
        String readmePath = ChallengeTemplateContent.path(editorRoot, layout.readme());
        if (contentOf(mainFiles, readmePath).isEmpty()) {
            missing.add(readmePath);
        }
        Optional<String> keyContent = answerKeyContent(editorRoot, mainFiles, hiddenFiles);
        if (keyContent.isEmpty()) {
            missing.add(AnswerKey.PATH);
            // An SQL challenge has no source file to start from: its starter text is optional.
            if (type != ChallengeType.SQL_QUERY) {
                String mainPath = ChallengeTemplateContent.path(editorRoot, layout.mainSource());
                if (contentOf(mainFiles, mainPath).isEmpty()) {
                    missing.add(mainPath);
                }
            }
            return List.copyOf(missing);
        }
        try {
            AnswerKey key = AnswerKeyParser.parse(keyContent.get(), layout.mainSource());
            String source = contentOf(mainFiles, ChallengeTemplateContent.path(editorRoot, key.source())).orElse(null);
            AnswerKeyValidator.validate(key, type, source)
                    .forEach(problem -> missing.add(AnswerKey.PATH + PROBLEM_SEPARATOR + problem));
        } catch (InvalidAnswerKeyException invalid) {
            invalid.getProblems().forEach(problem -> missing.add(AnswerKey.PATH + PROBLEM_SEPARATOR + problem));
        }
        return List.copyOf(missing);
    }

    /**
     * Finds the answer key of an inline template, on the hidden branch or,
     * while it is being saved, under the editor root.
     * @param editorRoot the configured editor root
     * @param mainFiles the files of the main branch
     * @param hiddenFiles the files of the hidden tests branch
     * @return the content of the answer key, empty when there is none
     */
    static Optional<String> answerKeyContent(String editorRoot, List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> hiddenFiles) {
        String editorKeyPath = ChallengeTemplateContent.path(editorRoot, AnswerKey.PATH);
        return Stream.concat(hiddenFiles.stream(), mainFiles.stream())
                .filter(file -> AnswerKey.PATH.equals(file.path()) || editorKeyPath.equals(file.path()))
                .map(WorkspaceFile::content)
                .filter(content -> content != null && !content.isBlank())
                .findFirst();
    }

    private static Optional<String> contentOf(List<WorkspaceFile> files, String path) {
        return files.stream()
                .filter(file -> path.equals(file.path()) && file.content() != null && !file.content().isBlank())
                .map(WorkspaceFile::content)
                .findFirst();
    }
}
