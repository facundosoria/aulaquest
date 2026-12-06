package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.BlobSource;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationStatus;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;

/**
 * The reference Java plus H2 template that ships in {@code docs/integration/java-h2-template}, run through the static
 * validation exactly as the repository of a professor would be: the public part as {@code main}, the {@code tests/}
 * folder as the private branch. It must have no ERROR in any {@code INV-*} or {@code SUP-*} rule, and the dependency on
 * H2 must not be reported as one the executor cannot resolve, because the Java runner image carries the jar.
 */
class JavaH2TemplateValidationTest {

    private static final Path TEMPLATE = Path.of("docs", "integration", "java-h2-template");

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-30T12:00:00Z"), ZoneOffset.UTC);

    @Test
    void theReferenceTemplateHasNoErrorAndNoWarningForItsH2Dependency() throws IOException {
        TemplateValidationReport report = validate();

        System.out.println("JAVA-H2 TEMPLATE REPORT status=" + report.status() + " errors=" + report.errorCount()
                + " warnings=" + report.warningCount() + " files=" + report.fileCount() + " projects="
                + report.detectedProjects());
        report.diagnostics().forEach(diagnostic -> System.out.println("  " + diagnostic.severity() + " "
                + diagnostic.code() + " " + diagnostic.branch() + " " + diagnostic.path() + ": "
                + diagnostic.message()));
        assertThat(report.errorCount()).isZero();
        assertThat(report.status()).isIn(ValidationStatus.VALID, ValidationStatus.VALID_WITH_WARNINGS);
        assertThat(report.diagnostics()).filteredOn(diagnostic -> diagnostic.severity() != DiagnosticSeverity.INFO)
                .extracting(diagnostic -> diagnostic.code()).doesNotContain("SUP-005");
        assertThat(report.detectedProjects()).extracting("kind").contains("maven");
    }

    @Test
    void aDependencyThatIsNeitherJUnitNorH2IsStillWarnedAbout() throws IOException {
        RepoFixture main = publicFiles();
        String pom = Files.readString(TEMPLATE.resolve("pom.xml")).replace("</dependencies>",
                "<dependency><groupId>org.apache.commons</groupId><artifactId>commons-lang3</artifactId>"
                        + "<version>3.14.0</version></dependency></dependencies>");
        main.file("pom.xml", pom);

        TemplateValidationReport report = run(main, privateFiles());

        assertThat(report.diagnostics()).anySatisfy(diagnostic -> {
            assertThat(diagnostic.code()).isEqualTo("SUP-005");
            assertThat(diagnostic.message()).contains("1 dependencies besides JUnit and H2");
        });
    }

    private TemplateValidationReport validate() throws IOException {
        return run(publicFiles(), privateFiles());
    }

    private static TemplateValidationReport run(RepoFixture main, RepoFixture tests) {
        TemplateContentFacts facts = new TemplateContentFacts(ProgrammingLanguage.JAVA, null, FrontendKind.NONE,
                JavaProjectLayout.INSTANCE, "", true);
        BlobSource source = (tree, entries, max) -> (TemplateTree.MAIN.equals(tree.branch()) ? main : tests).source()
                .read(tree, entries, max);
        return new TemplateValidator(rules(), CLOCK).validate(facts, main.main(), tests.tests(),
                new TemplateValidationProperties().limits(), source, List.of());
    }

    private static RepoFixture publicFiles() throws IOException {
        return load(false);
    }

    private static RepoFixture privateFiles() throws IOException {
        return load(true);
    }

    private static RepoFixture load(boolean privateOnly) throws IOException {
        RepoFixture fixture = new RepoFixture();
        try (Stream<Path> paths = Files.walk(TEMPLATE)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                String relative = TEMPLATE.relativize(file).toString().replace('\\', '/');
                if (relative.startsWith("tests/") == privateOnly) {
                    fixture.file(relative, Files.readString(file));
                }
            }
        }
        return fixture;
    }

    private static List<TemplateValidationRule> rules() {
        return List.of(new PathSafetyRule(), new CaseCollisionRule(), new UnsupportedEntryRule(), new LimitsRule(),
                new GeneratedDirectoryRule(), new SecretRule(), new BinaryFileRule(), new ToolchainEnabledRule(),
                new RequiredFilesRule(), new PrivateMaterialRule(), new DescriptorSyntaxRule(),
                new BuildConfigRule(), new TestsPresenceRule(), new LanguageConsistencyRule());
    }
}
