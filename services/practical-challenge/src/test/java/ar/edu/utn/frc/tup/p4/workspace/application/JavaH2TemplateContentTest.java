package ar.edu.utn.frc.tup.p4.workspace.application;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * The reference Java plus H2 template satisfies the layout that the certification of {@link WorkspaceService} requires:
 * every piece the layout names is there, and a template without its private tests is still reported as incomplete.
 */
class JavaH2TemplateContentTest {

    private static final Path TEMPLATE = Path.of("docs", "integration", "java-h2-template");

    @Test
    void theTemplateIsCompleteForTheJavaLayout() throws IOException {
        assertThat(ChallengeTemplateContent.missing("", publicFiles(), privateFiles())).isEmpty();
    }

    @Test
    void withoutItsPrivateTestsTheSameTemplateIsReportedIncomplete() throws IOException {
        assertThat(ChallengeTemplateContent.missing("", publicFiles(), List.of())).isNotEmpty()
                .anySatisfy(piece -> assertThat(piece).contains("grading.yml"));
    }

    private static List<WorkspaceFile> publicFiles() throws IOException {
        return read(false);
    }

    private static List<WorkspaceFile> privateFiles() throws IOException {
        return read(true);
    }

    private static List<WorkspaceFile> read(boolean privateOnly) throws IOException {
        List<WorkspaceFile> files = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(TEMPLATE)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                String relative = TEMPLATE.relativize(file).toString().replace('\\', '/');
                if (relative.startsWith("tests/") == privateOnly) {
                    files.add(new WorkspaceFile(relative, Files.readString(file)));
                }
            }
        }
        return files;
    }
}
