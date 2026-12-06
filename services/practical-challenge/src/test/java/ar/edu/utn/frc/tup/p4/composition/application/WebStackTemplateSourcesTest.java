package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebStackTemplateSourcesTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static WebStackTemplateSources sources(WebStackSettings settings) {
        return new WebStackTemplateSources(Map.of("spring-boot", settings)::get,
                (repository, commit, organization) -> List.of());
    }

    @Test
    void aCompletePinResolvesToAVerifiedSource() {
        TemplateSource source = sources(new WebStackSettings(true, "p", "org/spring-template", SHA))
                .resolve("spring-boot");

        assertThat(source.verified()).isTrue();
        assertThat(source.repository()).isEqualTo("org/spring-template");
        assertThat(source.commitSha()).isEqualTo(SHA);
    }

    @Test
    void aShortOrBranchPinIsRefused() {
        for (String pin : new String[] {"abc1234", "main", SHA.toUpperCase(), SHA + "0", " "}) {
            TemplateSource source = sources(new WebStackSettings(true, "p", "org/r", pin)).resolve("spring-boot");
            assertThat(source.unavailableCode()).as(pin).isEqualTo("TEMPLATE_PIN_MISSING");
        }
    }

    @Test
    void aMissingRepositoryOrUnknownStackIsUnavailable() {
        assertThat(sources(new WebStackSettings(true, "p", " ", SHA)).resolve("spring-boot").unavailableCode())
                .isEqualTo("TEMPLATE_SOURCE_UNAVAILABLE");
        assertThat(sources(WebStackSettings.NONE).resolve("other").unavailableCode())
                .isEqualTo("TEMPLATE_SOURCE_UNAVAILABLE");
        assertThat(sources(WebStackSettings.NONE).resolve(null).unavailableCode())
                .isEqualTo("TEMPLATE_SOURCE_UNAVAILABLE");
    }

    @Test
    void privateFilesAreNeverScaffolded() {
        List<WorkspaceFile> all = List.of(new WorkspaceFile("pom.xml", "x"), new WorkspaceFile("src/A.java", "x"),
                new WorkspaceFile("tests/Hidden.java", "x"), new WorkspaceFile(".tpi/composition.json", "x"),
                new WorkspaceFile("grading.yml", "x"), new WorkspaceFile("src/tests/Visible.java", "x"));
        WebStackTemplateSources reader = new WebStackTemplateSources(
                id -> new WebStackSettings(true, "p", "org/r", SHA), (repository, commit, organization) -> all);

        List<WorkspaceFile> files = reader.read(reader.resolve("spring-boot"), UUID.randomUUID());

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactly("pom.xml", "src/A.java", "src/tests/Visible.java");
    }

    @Test
    void privateFilesAreDroppedWhateverTheirCaseAndDepth() {
        List<WorkspaceFile> all = List.of(new WorkspaceFile("pom.xml", "x"),
                new WorkspaceFile("Tests/Hidden.java", "x"), new WorkspaceFile("TESTS/Hidden.java", "x"),
                new WorkspaceFile(".TPI/composition.json", "x"), new WorkspaceFile(".GIT/config", "x"),
                new WorkspaceFile("Grading.YML", "x"), new WorkspaceFile("sub/grading.yml", "x"),
                new WorkspaceFile("x/.tpi/composition.json", "x"), new WorkspaceFile("x/.Git/config", "x"),
                new WorkspaceFile("src/tests/Visible.java", "x"));
        WebStackTemplateSources reader = new WebStackTemplateSources(
                id -> new WebStackSettings(true, "p", "org/r", SHA), (repository, commit, organization) -> all);

        List<WorkspaceFile> files = reader.read(reader.resolve("spring-boot"), UUID.randomUUID());

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("pom.xml", "src/tests/Visible.java");
    }

    @Test
    void anUnverifiedSourceCannotBeRead() {
        WebStackTemplateSources reader = sources(WebStackSettings.NONE);

        assertThatThrownBy(() -> reader.read(reader.resolve("spring-boot"), UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
