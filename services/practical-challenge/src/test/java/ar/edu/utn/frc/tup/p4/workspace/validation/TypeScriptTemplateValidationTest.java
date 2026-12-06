package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.BlobSource;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Validates the reference TypeScript template as public and private Git branches. */
class TypeScriptTemplateValidationTest {

    private static final Path TEMPLATE = Path.of("docs", "integration", "typescript-template");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-01T12:00:00Z"), ZoneOffset.UTC);

    @Test
    void referenceTemplateIsStaticallyValidWithoutErrors() throws IOException {
        RepoFixture main = load(false);
        RepoFixture tests = load(true);
        TemplateContentFacts facts = new TemplateContentFacts(ProgrammingLanguage.TYPESCRIPT, null, FrontendKind.NONE,
                TypeScriptProjectLayout.INSTANCE, "", true);
        BlobSource source = (tree, entries, max) -> (TemplateTree.MAIN.equals(tree.branch()) ? main : tests).source()
                .read(tree, entries, max);
        TemplateValidationReport report = new TemplateValidator(rules(), CLOCK).validate(
                facts, main.main(), tests.tests(), new TemplateValidationProperties().limits(), source, List.of());

        assertThat(report.errorCount()).as(report.diagnostics().toString()).isZero();
        assertThat(report.status()).as(report.diagnostics().toString()).isEqualTo(ValidationStatus.VALID);
        assertThat(report.detectedProjects()).extracting("kind").contains("node", "typescript");
    }

    private static RepoFixture load(boolean privateOnly) throws IOException {
        RepoFixture fixture = new RepoFixture();
        try (Stream<Path> paths = Files.walk(TEMPLATE)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                String relative = TEMPLATE.relativize(file).toString().replace('\\', '/');
                if (!relative.startsWith("node_modules/") && relative.startsWith("tests/") == privateOnly) {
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
