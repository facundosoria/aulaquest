package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.AngularProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.BlobSource;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;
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

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Golden tests of the static validation: every rule runs over a repository described in memory. Nothing is
 * executed and no provider is involved, so the tests also prove that a verdict needs only the inventory and the few
 * files the validator reads.
 */
class TemplateValidatorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-29T12:00:00Z"), ZoneOffset.UTC);

    private static final String POM = "<?xml version=\"1.0\"?><project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
            + "<modelVersion>4.0.0</modelVersion><dependencies><dependency><groupId>org.junit.jupiter</groupId>"
            + "<artifactId>junit-jupiter</artifactId></dependency></dependencies></project>";

    private final ValidationLimits limits = new TemplateValidationProperties().limits();

    private final TemplateValidator validator = new TemplateValidator(allRules(), CLOCK);

    // ---- valid repositories -------------------------------------------------------------------------------

    @Test
    void aWellFormedJavaTemplateIsValid() {
        TemplateValidationReport report = validate(java(), hiddenTests());

        assertThat(report.status()).isEqualTo(ValidationStatus.VALID);
        assertThat(report.diagnostics()).isEmpty();
        assertThat(report.detectedProjects()).extracting("kind").containsExactly("maven");
        assertThat(report.mainSha()).isEqualTo("a".repeat(40));
    }

    @Test
    void javaScriptTypeScriptAndAngularTemplatesAreValid() {
        RepoFixture javascript = new RepoFixture().file("package.json", "{\"name\":\"ejercicio\",\"scripts\":{\"test\":\"vitest\"}}")
                .file("README.md", "# x").file("src/index.js", "export const a = 1;")
                .file("visible/index.test.js", "test('a', () => {});");
        RepoFixture angular = new RepoFixture().file("package.json", "{\"name\":\"ng\"}").file("README.md", "# x")
                .file("angular.json", "{ // comments are legal in angular.json\n \"version\": 1, }")
                .file("tsconfig.json", "{ /* comment */ \"compilerOptions\": {\"strict\": true,}, }")
                .file("src/app.component.ts", "export class AppComponent {}")
                .file("src/app.component.spec.ts", "describe('x', () => {});");

        assertThat(run(ProgrammingLanguage.JAVASCRIPT, JavaScriptProjectLayout.INSTANCE, javascript, null,
                List.of()).status()).isEqualTo(ValidationStatus.VALID);
        assertThat(run(ProgrammingLanguage.TYPESCRIPT, AngularProjectLayout.INSTANCE, angular, null,
                List.of()).status()).isEqualTo(ValidationStatus.VALID);
    }

    // ---- inventory and safety -----------------------------------------------------------------------------

    @Test
    void symlinksSubmodulesAndLfsPointersAreRefusedWithoutFollowingThem() {
        RepoFixture main = java().symlink("src/link", "../../secret").submodule("vendor/lib")
                .file("assets/data.csv", "version https://git-lfs.github.com/spec/v1\noid sha256:" + "0".repeat(64)
                        + "\nsize 99999\n");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "INV-003")).containsExactlyInAnyOrder("src/link", "vendor/lib",
                "assets/data.csv");
        assertThat(report.status()).isEqualTo(ValidationStatus.UNSUPPORTED);
    }

    @Test
    void unsafeAndWindowsHostilePathsAreRefused() {
        RepoFixture main = java().file("src/aux.java", "x").file("docs/con.txt", "x").file("docs/LPT9", "x")
                .file("docs/trailing.", "x").file("docs/what?.txt", "x").file("../escape.txt", "x")
                .file("/absolute.txt", "x").file("C:/drive.txt", "x").file(".git/config", "x")
                .file("docs/" + "n".repeat(101), "x").file("docs/tab\u0009.txt", "x");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "INV-001")).contains("src/aux.java", "docs/con.txt", "docs/LPT9",
                "docs/trailing.", "docs/what?.txt", "../escape.txt", "/absolute.txt", "C:/drive.txt",
                ".git/config", "docs/" + "n".repeat(101), "docs/tab\u0009.txt");
        assertThat(report.status()).isEqualTo(ValidationStatus.INVALID);
    }

    @Test
    void collisionsByCaseOrUnicodeNormalizationAreRefused() {
        RepoFixture main = java().file("docs/Readme.md", "a").file("docs/README.md", "b")
                .file("docs/caf\u00e9.txt", "a").file("docs/cafe\u0301.txt", "b");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "INV-002")).containsExactlyInAnyOrder("docs/README.md", "docs/cafe\u0301.txt");
    }

    @Test
    void exceedingTheConfiguredBoundsIsRefusedInsteadOfTruncating() {
        ValidationLimits tight = new ValidationLimits(3, 100, 150, 2, 200, 100, 300, 262_144, 20_000,
                Set.of("node_modules"), Set.of());
        RepoFixture main = new RepoFixture().file("a/b/c/deep.txt", "x").file("big.txt", "x".repeat(160))
                .file("c.txt", "x").file("d.txt", "x");

        TemplateValidationReport report = validate(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE, main,
                new RepoFixture(), List.of(), tight);

        assertThat(messages(report, "INV-004")).anyMatch(text -> text.contains("deeper than 2"))
                .anyMatch(text -> text.contains("larger than 100")).anyMatch(text -> text.contains("limit is 3"))
                .anyMatch(text -> text.contains("limit is 150"));
    }

    @Test
    void anInventoryOverTheLimitsIsRejectedWithoutDownloadingAnyContent() {
        ValidationLimits tight = new ValidationLimits(2, 100, 150, 20, 200, 100, 300, 262_144, 20_000,
                Set.of("node_modules"), Set.of());
        RepoFixture main = new RepoFixture().file("a.java", "x").file("b.java", "x").file("c.java", "x");
        BlobSource forbidden = (tree, entries, max) -> {
            throw new AssertionError("no content may be downloaded when the inventory is over the limits");
        };

        TemplateValidationReport report = validator.validate(facts(ProgrammingLanguage.JAVA,
                JavaProjectLayout.INSTANCE), main.main(), TemplateTree.absent(TemplateTree.TESTS), tight, forbidden,
                List.of());

        assertThat(report.status()).isEqualTo(ValidationStatus.INVALID);
        assertThat(messages(report, "INV-004")).anyMatch(text -> text.contains("limit is 2"));
    }

    @Test
    void versionedDependencyAndBuildFoldersAreFlaggedOncePerFolder() {
        RepoFixture main = java().file("node_modules/x/index.js", "1").file("node_modules/y/index.js", "2")
                .file("dist/app.js", "3").file("target/classes/A.class", "4");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "INV-005")).containsExactlyInAnyOrder("node_modules", "target");
        assertThat(report.diagnostics()).anyMatch(diagnostic -> "INV-005".equals(diagnostic.code())
                && diagnostic.severity() == DiagnosticSeverity.WARN && "dist".equals(diagnostic.path()));
    }

    @Test
    void secretsAreFlaggedByFileWithoutEchoingTheirValue() throws Exception {
        String token = "ghp_" + "A".repeat(36);
        RepoFixture main = java().file("config/id.txt", "-----BEGIN RSA PRIVATE KEY-----\nMIIEvQSECRETBODY\n")
                .file(".env", "API_KEY=SECRETVALUE\n").file(".env.example", "API_KEY=changeme\n")
                .file("notes/token.txt", "use " + token + " to log in");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "INV-006")).containsExactlyInAnyOrder("config/id.txt", ".env");
        assertThat(report.diagnostics()).anyMatch(diagnostic -> "INV-006".equals(diagnostic.code())
                && diagnostic.severity() == DiagnosticSeverity.WARN && "notes/token.txt".equals(diagnostic.path()));
        assertThat(report.diagnostics()).noneMatch(diagnostic -> ".env.example".equals(diagnostic.path()));
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(report);
        assertThat(json).doesNotContain("SECRETBODY", "SECRETVALUE", token);
    }

    @Test
    void binaryAndNonUtf8FilesAreRecordedNeverDropped() {
        RepoFixture main = java().bytes("assets/logo.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 1, 2})
                .bytes("docs/latin1.txt", new byte[] {'c', 'a', 'f', (byte) 0xE9});

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(report.binaryCount()).isEqualTo(2);
        assertThat(report.diagnostics()).filteredOn(diagnostic -> "INV-007".equals(diagnostic.code()))
                .extracting(TemplateDiagnostic::path).containsExactlyInAnyOrder("assets/logo.png", "docs/latin1.txt");
        assertThat(report.diagnostics()).filteredOn(diagnostic -> "INV-007".equals(diagnostic.code()))
                .allMatch(diagnostic -> diagnostic.severity() == DiagnosticSeverity.INFO);
    }

    // ---- structure and support ----------------------------------------------------------------------------

    @Test
    void anUnsupportedToolchainIsReportedAsUnsupportedNotInvalid() {
        TemplateContentFacts facts = new TemplateContentFacts(ProgrammingLanguage.CSHARP, null, FrontendKind.NONE,
                CSharpProjectLayout.INSTANCE, "", false);

        TemplateValidationReport report = validator.validate(facts, java().main(), hiddenTests().tests(), limits,
                combined(java(), hiddenTests()), List.of());

        assertThat(report.diagnostics()).anyMatch(diagnostic -> "SUP-001".equals(diagnostic.code())
                && diagnostic.category() == DiagnosticCategory.UNSUPPORTED);
    }

    @Test
    void missingPiecesOfTheLayoutMakeTheTemplateIncomplete() {
        TemplateValidationReport report = run(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE, java(),
                hiddenTests(), List.of("tests/grading.yml", "README.md"));

        assertThat(report.diagnostics()).filteredOn(diagnostic -> "SUP-002".equals(diagnostic.code())).hasSize(2)
                .allMatch(diagnostic -> diagnostic.category() == DiagnosticCategory.INCOMPLETE_CONFIGURATION);
        assertThat(report.status()).isEqualTo(ValidationStatus.INVALID);
    }

    @Test
    void privateMaterialOnThePublicBranchIsRefused() {
        RepoFixture main = java().file("grading.yml", "tests: []").file("tests/src/test/java/ar/edu/utn/hidden/H.java",
                "class H {}");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "SUP-003")).containsExactlyInAnyOrder("grading.yml",
                "tests/src/test/java/ar/edu/utn/hidden/H.java");
    }

    @Test
    void malformedDescriptorsAreRefusedWithoutEvaluatingThem() {
        RepoFixture main = java().file("pom.xml", "<project><unclosed></project>")
                .file("package.json", "{\"name\": }").file("tsconfig.json", "{ \"a\": 1 ")
                .file("global.json", "[1, 2,]");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "SUP-004")).containsExactlyInAnyOrder("pom.xml", "package.json",
                "tsconfig.json", "global.json");
    }

    @Test
    void anXmlDescriptorWithAnExternalEntityIsRejectedWithoutResolvingAnything() {
        RepoFixture main = java().file("pom.xml", "<?xml version=\"1.0\"?><!DOCTYPE project [<!ENTITY xxe SYSTEM "
                + "\"file:///etc/passwd\">]><project><name>&xxe;</name></project>");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "SUP-004")).containsExactly("pom.xml");
        assertThat(report.diagnostics()).noneMatch(diagnostic -> diagnostic.message().contains("root:"));
    }

    @Test
    void yamlWithRecursiveAliasesOrExplosiveExpansionIsRejected() {
        String recursive = "a: &x\n  - *x\n";
        String explosion = "a: &a [x, x, x, x, x, x, x, x, x]\n" + "b: &b [*a, *a, *a, *a, *a, *a, *a, *a, *a]\n"
                + "c: &c [*b, *b, *b, *b, *b, *b, *b, *b, *b]\n" + "d: [*c, *c, *c, *c, *c, *c, *c, *c, *c]\n";

        assertThat(errorPaths(validate(java(), hiddenTests().file("grading.yml", recursive)), "SUP-004"))
                .containsExactly("grading.yml");
        assertThat(errorPaths(validate(java(), hiddenTests().file("grading.yml", explosion)), "SUP-004"))
                .containsExactly("grading.yml");
    }

    @Test
    void buildConfigurationTheManagedExecutorDoesNotRunIsReportedWithItsSeverity() {
        RepoFixture csharp = new RepoFixture().file("src/Exercise/Solution.cs", "class S {}")
                .file("src/Exercise/Exercise.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\"><Target Name=\"x\">"
                        + "<Exec Command=\"curl http://example.invalid\"/></Target></Project>")
                .file("Directory.Build.props", "<Project/>");
        RepoFixture node = new RepoFixture().file("package.json", "{\"scripts\":{\"postinstall\":\"node a.js\"},"
                + "\"dependencies\":{\"left-pad\":\"1.0.0\",\"evil\":\"git+https://example.invalid/x.git\"}}")
                .file("README.md", "# x").file("src/index.js", "1").file("vitest.config.mjs", "export default {}");
        RepoFixture maven = new RepoFixture().file("pom.xml", "<project><dependencies><dependency>"
                + "<groupId>com.google.guava</groupId><artifactId>guava</artifactId></dependency></dependencies>"
                + "<build><plugins><plugin><artifactId>p</artifactId></plugin></plugins></build></project>")
                .file("src/main/java/ar/edu/utn/Main.java", "class Main {}");

        TemplateValidationReport csharpReport = run(ProgrammingLanguage.CSHARP, CSharpProjectLayout.INSTANCE, csharp,
                null, List.of());
        TemplateValidationReport nodeReport = run(ProgrammingLanguage.JAVASCRIPT, JavaScriptProjectLayout.INSTANCE,
                node, null, List.of());
        TemplateValidationReport mavenReport = run(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE, maven, null,
                List.of());

        assertThat(csharpReport.status()).isEqualTo(ValidationStatus.UNSUPPORTED);
        assertThat(errorPaths(csharpReport, "SUP-005")).containsExactlyInAnyOrder("src/Exercise/Exercise.csproj",
                "Directory.Build.props");
        assertThat(nodeReport.status()).isEqualTo(ValidationStatus.UNSUPPORTED);
        assertThat(messages(nodeReport, "SUP-005")).anyMatch(text -> text.contains("postinstall"))
                .anyMatch(text -> text.contains("URL, a Git repository"))
                .anyMatch(text -> text.contains("Vite or Vitest"));
        assertThat(mavenReport.diagnostics()).filteredOn(diagnostic -> "SUP-005".equals(diagnostic.code()))
                .hasSize(2).allMatch(diagnostic -> diagnostic.severity() == DiagnosticSeverity.WARN);
        assertThat(mavenReport.status()).isEqualTo(ValidationStatus.VALID_WITH_WARNINGS);
    }

    @Test
    void anExerciseWithoutAnyTestWarnsButStaysValid() {
        RepoFixture main = new RepoFixture().file("pom.xml", POM).file("README.md", "# x")
                .file("src/main/java/ar/edu/utn/Main.java", "class Main {}");

        TemplateValidationReport report = validate(main, new RepoFixture().file("grading.yml", "tests: []"));

        assertThat(report.diagnostics()).filteredOn(diagnostic -> "SUP-006".equals(diagnostic.code())).hasSize(1);
        assertThat(report.status()).isEqualTo(ValidationStatus.VALID_WITH_WARNINGS);
    }

    @Test
    void aDeclaredLanguageThatContradictsTheRepositoryIsAnError() {
        RepoFixture mavenOnly = new RepoFixture().file("pom.xml", POM).file("src/Main.java", "class Main {}");
        RepoFixture withCsharp = new RepoFixture().file("pom.xml", POM).file("src/Solution.cs", "class S {}");

        TemplateValidationReport contradiction = run(ProgrammingLanguage.CSHARP, CSharpProjectLayout.INSTANCE,
                mavenOnly, null, List.of());
        TemplateValidationReport mixed = run(ProgrammingLanguage.CSHARP, CSharpProjectLayout.INSTANCE, withCsharp,
                null, List.of());

        assertThat(messages(contradiction, "SUP-007")).singleElement().asString().contains("CSHARP")
                .contains("maven (pom.xml)");
        assertThat(messages(mixed, "SUP-007")).isEmpty();
    }

    @Test
    void inlineExercisesAreNotAskedForTests() {
        TemplateContentFacts sql = new TemplateContentFacts(ProgrammingLanguage.SQL, ChallengeType.SQL_QUERY,
                FrontendKind.NONE, JavaProjectLayout.INSTANCE, "", true);

        TemplateValidationReport report = validator.validate(sql, new RepoFixture().file("README.md", "# q").main(),
                TemplateTree.absent(TemplateTree.TESTS), limits, new RepoFixture().source(), List.of());

        assertThat(report.diagnostics()).noneMatch(diagnostic -> "SUP-006".equals(diagnostic.code()));
    }

    // ---- engine properties ----------------------------------------------------------------------------------

    @Test
    void theReportNeverCarriesFileContentAndStaysBounded() throws Exception {
        RepoFixture main = java().file("src/main/java/ar/edu/utn/Secret.java", "class Secret { String s = \"MARKER-9981\"; }");
        for (int index = 0; index < 400; index++) {
            main.symlink("links/l" + index, "../x");
        }

        TemplateValidationReport report = validate(main, hiddenTests());

        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(report);
        assertThat(json).doesNotContain("MARKER-9981");
        assertThat(report.diagnostics().size()).isLessThanOrEqualTo(TemplateValidator.MAX_DIAGNOSTICS + 1);
        assertThat(report.errorCount()).as("every finding is counted even when its detail is not shown")
                .isGreaterThanOrEqualTo(400);
        assertThat(report.status()).isEqualTo(ValidationStatus.UNSUPPORTED);
        assertThat(report.diagnostics().get(report.diagnostics().size() - 1).message()).contains("more findings")
                .contains("errors");
    }

    @Test
    void aBlockingErrorIsNeverPushedOutOfTheReportByAPileOfWarnings() {
        RepoFixture main = java().file("zzz/server.pem", "-----BEGIN RSA PRIVATE KEY-----\nabc");
        for (int index = 0; index < 400; index++) {
            main.file("credentials/c" + index + "/id_rsa", "not a key");
        }

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(report.status()).isEqualTo(ValidationStatus.INVALID);
        assertThat(report.errorCount()).isEqualTo(1);
        assertThat(report.warningCount()).isGreaterThanOrEqualTo(400);
        assertThat(errorPaths(report, "INV-006")).containsExactly("zzz/server.pem");
    }

    @Test
    void aFileAndAFolderWithTheSameNameWhenCaseIsIgnoredAreRefused() {
        RepoFixture main = java().file("Assets", "a file").file("assets/icon.txt", "x")
                .file("docs/Notes", "a file").file("docs/notes/more.txt", "x");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(errorPaths(report, "INV-002")).containsExactlyInAnyOrder("Assets", "docs/Notes");
    }

    @Test
    void anotherRuleCanBePluggedInWithoutTouchingTheCore() {
        TemplateValidationRule composition = new TemplateValidationRule() {
            @Override
            public String code() {
                return "CMP-001";
            }

            @Override
            public Stage stage() {
                return Stage.STRUCTURE;
            }

            @Override
            public List<TemplateDiagnostic> evaluate(ValidationContext context) {
                return List.of(TemplateDiagnostic.warn("CMP-001", DiagnosticCategory.INCOMPLETE_CONFIGURATION, null,
                        null, "A component declares no task", "Declare one."));
            }
        };
        List<TemplateValidationRule> rules = new ArrayList<>(allRules());
        rules.add(composition);

        TemplateValidationReport report = new TemplateValidator(rules, CLOCK).validate(facts(ProgrammingLanguage.JAVA,
                JavaProjectLayout.INSTANCE), java().main(), hiddenTests().tests(), limits,
                combined(java(), hiddenTests()), List.of());

        assertThat(report.diagnostics()).extracting(TemplateDiagnostic::code).contains("CMP-001");
        assertThat(report.status()).isEqualTo(ValidationStatus.VALID_WITH_WARNINGS);
    }

    @Test
    void aRuleThatFailsInternallyIsAnInfrastructureErrorNeverInvalidContent() {
        TemplateValidationRule broken = new TemplateValidationRule() {
            @Override
            public String code() {
                return "BRK-001";
            }

            @Override
            public Stage stage() {
                return Stage.INVENTORY;
            }

            @Override
            public List<TemplateDiagnostic> evaluate(ValidationContext context) {
                throw new IllegalStateException("boom with a secret path /home/professor");
            }
        };

        TemplateValidationReport report = new TemplateValidator(List.of(broken), CLOCK).validate(
                facts(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE), java().main(), hiddenTests().tests(),
                limits, combined(java(), hiddenTests()), List.of());

        assertThat(report.status()).isEqualTo(ValidationStatus.ERROR);
        assertThat(report.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.category()).isEqualTo(DiagnosticCategory.INFRASTRUCTURE);
            assertThat(diagnostic.message()).doesNotContain("/home/professor");
        });
    }

    @Test
    void theTimeBudgetIsRespected() {
        ValidationLimits instant = new ValidationLimits(500, 1_048_576, 8_388_608, 20, 200, 100, 300, 262_144, 0,
                Set.of(), Set.of());

        TemplateValidationReport report = validate(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE, java(),
                hiddenTests(), List.of(), instant);

        assertThat(report.status()).isEqualTo(ValidationStatus.ERROR);
        assertThat(report.diagnostics()).anyMatch(diagnostic -> diagnostic.message().contains("time budget"));
    }

    @Test
    void detectsTheProjectsTheDescriptorsReveal() {
        RepoFixture main = java().file("backend/pom.xml", POM).file("front/package.json", "{}")
                .file("front/angular.json", "{}").file("api/Api.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\"/>");

        TemplateValidationReport report = validate(main, hiddenTests());

        assertThat(report.detectedProjects()).extracting(project -> project.kind() + ":" + project.root())
                .contains("maven:", "maven:backend", "node:front", "angular:front", "dotnet:api");
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    private RepoFixture java() {
        return new RepoFixture().file("pom.xml", POM).file("README.md", "# Exercise")
                .file("src/main/java/ar/edu/utn/Main.java", "class Main {}")
                .file("src/test/java/ar/edu/utn/visible/SumaTest.java", "class SumaTest {}");
    }

    private RepoFixture hiddenTests() {
        return new RepoFixture().file("grading.yml", "tests: []")
                .file("src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}");
    }

    private TemplateValidationReport validate(RepoFixture main, RepoFixture tests) {
        return run(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE, main, tests, List.of());
    }

    private TemplateValidationReport run(ProgrammingLanguage language, ProjectLayout layout, RepoFixture main,
            RepoFixture tests, List<String> missing) {
        return validate(language, layout, main, tests, missing, limits);
    }

    private TemplateValidationReport validate(ProgrammingLanguage language, ProjectLayout layout, RepoFixture main,
            RepoFixture tests, List<String> missing, ValidationLimits bounds) {
        RepoFixture hidden = tests == null ? new RepoFixture() : tests;
        TemplateTree testsTree = tests == null ? TemplateTree.absent(TemplateTree.TESTS) : hidden.tests();
        return validator.validate(facts(language, layout), main.main(), testsTree, bounds, combined(main, hidden),
                missing);
    }

    private static TemplateContentFacts facts(ProgrammingLanguage language, ProjectLayout layout) {
        return new TemplateContentFacts(language, null, FrontendKind.NONE, layout, "", true);
    }

    private static BlobSource combined(RepoFixture main, RepoFixture tests) {
        return (tree, entries, max) -> (TemplateTree.MAIN.equals(tree.branch()) ? main : tests).source()
                .read(tree, entries, max);
    }

    private static Set<String> errorPaths(TemplateValidationReport report, String code) {
        return report.diagnostics().stream()
                .filter(diagnostic -> code.equals(diagnostic.code()) && diagnostic.severity() == DiagnosticSeverity.ERROR
                        && diagnostic.path() != null)
                .map(TemplateDiagnostic::path).collect(Collectors.toSet());
    }

    private static List<String> messages(TemplateValidationReport report, String code) {
        return report.diagnostics().stream().filter(diagnostic -> code.equals(diagnostic.code()))
                .map(TemplateDiagnostic::message).toList();
    }

    private static List<TemplateValidationRule> allRules() {
        return List.of(new PathSafetyRule(), new CaseCollisionRule(), new UnsupportedEntryRule(), new LimitsRule(),
                new GeneratedDirectoryRule(), new SecretRule(), new BinaryFileRule(), new ToolchainEnabledRule(),
                new RequiredFilesRule(), new PrivateMaterialRule(), new DescriptorSyntaxRule(),
                new BuildConfigRule(), new TestsPresenceRule(), new LanguageConsistencyRule());
    }
}
