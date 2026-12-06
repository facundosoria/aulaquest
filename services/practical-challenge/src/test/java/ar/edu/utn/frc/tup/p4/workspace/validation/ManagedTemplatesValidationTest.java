package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.BlobSource;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.BinaryFileRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.BuildConfigRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.CaseCollisionRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.DescriptorSyntaxRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.GeneratedDirectoryRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.LanguageConsistencyRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.LimitsRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.PathSafetyRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.PrivateMaterialRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.RequiredFilesRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.SecretRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.TestsPresenceRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ToolchainEnabledRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.UnsupportedEntryRule;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.stream.Stream;

/**
 * The templates the platform ships must pass its own validation in {@code on} mode: a rule that rejected them
 * would be too strict. The C# template is the one the Sandbox contract documents, split the way the repositories
 * are (the {@code tests/} wrapper is the private branch); the JavaScript one is the demo template.
 */
class ManagedTemplatesValidationTest {

    private final TemplateValidator validator = new TemplateValidator(List.of(new PathSafetyRule(),
            new CaseCollisionRule(), new UnsupportedEntryRule(), new LimitsRule(), new GeneratedDirectoryRule(),
            new SecretRule(), new BinaryFileRule(), new ToolchainEnabledRule(), new RequiredFilesRule(),
            new PrivateMaterialRule(), new DescriptorSyntaxRule(), new BuildConfigRule(), new TestsPresenceRule(),
            new LanguageConsistencyRule()), Clock.systemUTC());

    @Test
    void theDocumentedCSharpTemplateIsValid() {
        TemplateValidationReport report = validate(Path.of("docs/integration/csharp-template"),
                ProgrammingLanguage.CSHARP, CSharpProjectLayout.INSTANCE);

        assertThat(report.diagnostics()).filteredOn(diagnostic -> diagnostic.severity() == DiagnosticSeverity.ERROR)
                .isEmpty();
        assertThat(report.status().allowsCertification()).isTrue();
        assertThat(report.detectedProjects()).extracting("kind").contains("dotnet");
    }

    @Test
    void theDemoJavaScriptTemplateIsValid() {
        TemplateValidationReport report = validate(Path.of("src/main/resources/demo/javascript"),
                ProgrammingLanguage.JAVASCRIPT, JavaScriptProjectLayout.INSTANCE);

        assertThat(report.diagnostics()).filteredOn(diagnostic -> diagnostic.severity() == DiagnosticSeverity.ERROR)
                .isEmpty();
        assertThat(report.status().allowsCertification()).isTrue();
    }

    private TemplateValidationReport validate(Path root, ProgrammingLanguage language, ProjectLayout layout) {
        RepoFixture main = new RepoFixture();
        RepoFixture tests = new RepoFixture();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile).forEach(file -> {
                String path = root.relativize(file).toString().replace('\\', '/');
                try {
                    (path.startsWith("tests/") ? tests : main).bytes(path, Files.readAllBytes(file));
                } catch (IOException unreadable) {
                    throw new UncheckedIOException(unreadable);
                }
            });
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        BlobSource source = (tree, entries, max) -> ("main".equals(tree.branch()) ? main : tests).source()
                .read(tree, entries, max);
        return validator.validate(new TemplateContentFacts(language, null, FrontendKind.NONE, layout, "", true),
                main.main(), tests.tests(), new TemplateValidationProperties().limits(), source, List.of());
    }
}
