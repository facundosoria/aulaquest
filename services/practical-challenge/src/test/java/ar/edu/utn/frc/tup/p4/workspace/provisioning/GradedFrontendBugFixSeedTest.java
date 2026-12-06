package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.ComponentGradability;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Java bug-fixing challenge with a TypeScript or JavaScript frontend is generated with both components graded, so the
 * professor can plant the bug in either. The files are the ones of the composite template after the default Java bug
 * was seeded.
 */
class GradedFrontendBugFixSeedTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6, 2, 4);

    private static final List<WorkspaceFile> TEMPLATE_MAIN = List.of(
            new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile(".gitignore", "target/\n"),
            new WorkspaceFile(".mvn/wrapper/maven-wrapper.properties", "distributionUrl=x"),
            new WorkspaceFile("README.md", "# Challenge"),
            new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "package ar.edu.utn;\npublic final class Main {}\n"),
            new WorkspaceFile("frontend/package.json", "{}"),
            new WorkspaceFile("frontend/src/main.ts", "const app = 1;"),
            new WorkspaceFile("frontend/visible/dom.test.ts", "import { it } from 'vitest';"));

    private static final String GRADING = """
            schemaVersion: 1
            profile: java21-junit
            image: maven:3.9-eclipse-temurin-21
            limits:
              timeoutSec: 120
              memoryMb: 1024

            suites:
              - id: example
                name: "Example test"
                points: 100
                scoring: proportional
                select:
                  classes: ["ar.edu.utn.hidden.MainTest"]
            """;

    /** The tests branch of the composite template, with the default Java bug already seeded and selected. */
    private static List<WorkspaceFile> tests() {
        List<WorkspaceFile> seeded = new java.util.ArrayList<>(List.of(
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/MainTest.java", "class MainTest {}"),
                new WorkspaceFile("tests/grading.yml", GRADING)));
        ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA, TEMPLATE_MAIN, seeded)
                .stream()
                .filter(command -> WorkspaceService.TESTS_BRANCH.equals(command.branch()))
                .flatMap(command -> command.files().stream())
                .forEach(file -> {
                    seeded.removeIf(existing -> existing.path().equals(file.path()));
                    seeded.add(file);
                });
        return seeded;
    }

    /** The main branch of the composite template, with the default Java bug and its public test seeded. */
    private static List<WorkspaceFile> main() {
        Map<String, WorkspaceFile> seeded = new LinkedHashMap<>();
        TEMPLATE_MAIN.forEach(file -> seeded.put(file.path(), file));
        ChallengeTypeTemplateSeeder.commands(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA, TEMPLATE_MAIN, tests())
                .stream().filter(command -> WorkspaceService.MAIN_BRANCH.equals(command.branch()))
                .flatMap(command -> command.files().stream()).forEach(file -> seeded.put(file.path(), file));
        return List.copyOf(seeded.values());
    }

    private static Map<String, WorkspaceFile> applied(List<CommitCommand> commands) {
        Map<String, WorkspaceFile> tree = new LinkedHashMap<>();
        main().forEach(file -> tree.put(file.path(), file));
        tests().forEach(file -> tree.put(file.path(), file));
        for (CommitCommand command : commands) {
            command.deletedPaths().forEach(tree::remove);
            command.files().forEach(file -> tree.put(file.path(), file));
        }
        return tree;
    }

    @Test
    void writesAValidCompositionWhoseFrontendIsGradedWithItsStack() {
        List<CommitCommand> commands = GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(), tests());
        WorkspaceFile composition = applied(commands).get(CompositionDocument.PATH);
        CompositionDocument document = CompositionParser.parsePublic(
                composition.content().getBytes(StandardCharsets.UTF_8)).document();
        WorkspaceFile evaluationFile = applied(commands).get(EvaluationDocument.PATH);
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                evaluationFile.content().getBytes(StandardCharsets.UTF_8)).document();

        assertThat(CompositionValidator.validate(document, LIMITS)).isEmpty();
        assertThat(CompositionValidator.validate(document, evaluation, LIMITS)).isEmpty();
        assertThat(document.components()).extracting(CompositionDocument.Component::stackId)
                .containsExactly(null, "typescript-frontend");
        assertThat(document.components()).allMatch(ComponentGradability::isGradable);
        assertThat(evaluation.selectedComponents()).containsExactly("api", "web");
        assertThat(commands).extracting(CommitCommand::branch)
                .containsExactly(WorkspaceService.MAIN_BRANCH, WorkspaceService.TESTS_BRANCH);
    }

    @Test
    void movesTheJavaHiddenTestsUnderTheBackendAndGivesTheFrontendOneOfItsOwn() {
        Map<String, WorkspaceFile> tree = applied(GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(),
                tests()));

        assertThat(tree.keySet()).noneMatch(path -> path.startsWith("tests/src/"))
                .contains("tests/components/api/src/test/java/ar/edu/utn/hidden/MainTest.java",
                        "tests/components/api/src/test/java/ar/edu/utn/hidden/GeneratedBugFixTest.java",
                        "tests/components/web/tests/hidden/bug-fix.test.ts");
    }

    @Test
    void theGradingFileKeepsItsHeaderAndMapsOneSuiteToEachComponent() {
        String grading = applied(GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(), tests()))
                .get("tests/grading.yml").content();

        assertThat(grading).startsWith("schemaVersion: 1\nprofile: java21-junit\nimage: maven:3.9-eclipse-temurin-21")
                .contains("classes: [\"ar.edu.utn.hidden.MainTest\", \"ar.edu.utn.hidden.GeneratedBugFixTest\"]")
                .contains("classes: [\"tests/hidden/bug-fix.test.ts\"]")
                .contains("suite_to_component:").contains("backend: api").contains("frontend: web")
                .doesNotContain("id: example");
    }

    @Test
    void theResultIsADraftWhosePrivateTestsOfBothComponentsAreRecognized() {
        DraftSnapshot draft = DraftSnapshot.of(List.copyOf(applied(GradedFrontendBugFixSeed.commands(
                FrontendKind.TYPESCRIPT, main(), tests())).values()));

        assertThat(draft.problems()).isEmpty();
        assertThat(draft.misplacedTests()).isEmpty();
        assertThat(draft.privateClasses()).containsExactly("ar.edu.utn.hidden.GeneratedBugFixTest",
                "ar.edu.utn.hidden.MainTest", "tests/hidden/bug-fix.test.ts");
    }

    @Test
    void aJavaScriptFrontendGetsAJavaScriptTestAndItsOwnStack() {
        Map<String, WorkspaceFile> tree = applied(GradedFrontendBugFixSeed.commands(FrontendKind.JAVASCRIPT, main(),
                tests()));

        assertThat(tree).containsKey("tests/components/web/tests/hidden/bug-fix.test.js");
        assertThat(tree.get(CompositionDocument.PATH).content()).contains("\"stack_id\": \"javascript-frontend\"");
    }

    @Test
    void aTemplateWithoutHiddenJavaTestsStillGetsItsGradedFrontend() {
        List<CommitCommand> commands = GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(), List.of());

        assertThat(commands).hasSize(2);
        assertThat(commands.getLast().files()).extracting(WorkspaceFile::path)
                .contains("tests/components/web/tests/hidden/bug-fix.test.ts");
    }

    @Test
    void angularHasNoRunnerSoNothingChanges() {
        assertThat(GradedFrontendBugFixSeed.commands(FrontendKind.ANGULAR, main(), tests())).isEmpty();
        assertThat(GradedFrontendBugFixSeed.grades(FrontendKind.ANGULAR)).isFalse();
    }

    @Test
    void aTemplateThatAlreadyHasACompositionIsLeftAsItIs() {
        List<WorkspaceFile> withComposition = new java.util.ArrayList<>(main());
        withComposition.add(new WorkspaceFile(CompositionDocument.PATH, "{}"));
        List<WorkspaceFile> withAnotherComposition = new java.util.ArrayList<>(main());
        withAnotherComposition.add(new WorkspaceFile(CompositionDocument.PATH,
                GradedFrontendBugFixSeed.composition("javascript")));

        assertThat(GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, withComposition, tests())).isEmpty();
        assertThat(GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, withAnotherComposition, tests()))
                .as("a composition this seed did not write is never completed").isEmpty();
    }

    @Test
    void aRetryAfterTheCompositionCommitWritesTheTestsCommitAlone() {
        List<CommitCommand> first = GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(), tests());
        // The composition landed and the tests commit failed: a composition without the evaluation that selects it.
        List<WorkspaceFile> composedMain = new java.util.ArrayList<>(main());
        composedMain.addAll(first.get(0).files());

        List<CommitCommand> retry = GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, composedMain, tests());

        assertThat(retry).containsExactly(first.get(1));
        assertThat(retry.get(0).files()).extracting(WorkspaceFile::path)
                .contains(EvaluationDocument.PATH, "tests/components/web/tests/hidden/bug-fix.test.ts");
    }

    @Test
    void aRetryRecognizesItsCompositionHoweverTheProviderFormattedIt() {
        List<WorkspaceFile> composedMain = new java.util.ArrayList<>(main());
        composedMain.add(new WorkspaceFile(CompositionDocument.PATH,
                GradedFrontendBugFixSeed.composition("typescript").replace("\n", "\r\n").replace("  ", "\t")));

        assertThat(GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, composedMain, tests())).hasSize(1);
    }

    @Test
    void nothingIsLeftToWriteOnceTheEvaluationIsOnTheTestsBranch() {
        List<CommitCommand> first = GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(), tests());
        Map<String, WorkspaceFile> tree = applied(first);
        List<WorkspaceFile> main = tree.values().stream().filter(file -> !file.path().startsWith("tests/")).toList();
        List<WorkspaceFile> testsBranch = tree.values().stream().filter(file -> file.path().startsWith("tests/"))
                .toList();

        assertThat(GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main, testsBranch)).isEmpty();
    }

    private static List<WorkspaceFile> seededTree(FrontendKind kind) {
        return List.copyOf(applied(GradedFrontendBugFixSeed.commands(kind, main(), tests())).values());
    }

    private static CompositionDocument compositionOf(Map<String, WorkspaceFile> tree) {
        return CompositionParser.parsePublic(
                tree.get(CompositionDocument.PATH).content().getBytes(StandardCharsets.UTF_8)).document();
    }

    private static EvaluationDocument evaluationOf(Map<String, WorkspaceFile> tree) {
        return CompositionParser.parseEvaluation(
                tree.get(EvaluationDocument.PATH).content().getBytes(StandardCharsets.UTF_8)).document();
    }

    @Test
    void whatTheSeedProducesCanBePublished() {
        for (FrontendKind kind : List.of(FrontendKind.TYPESCRIPT, FrontendKind.JAVASCRIPT)) {
            Map<String, WorkspaceFile> tree = applied(GradedFrontendBugFixSeed.commands(kind, main(), tests()));

            assertThat(CompositionValidator.publicationBlockers(compositionOf(tree), evaluationOf(tree)))
                    .as("blockers of %s", kind).isEmpty();
        }
    }

    @Test
    void theJavaProjectMovesUnderTheBackendComponentAndTheFrontendStays() {
        Map<String, WorkspaceFile> tree = applied(GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(),
                tests()));
        CompositionDocument composition = compositionOf(tree);

        assertThat(composition.components()).extracting(CompositionDocument.Component::root)
                .containsExactly("components/api", "frontend");
        assertThat(evaluationOf(tree).components()).extracting(
                EvaluationDocument.ComponentEvaluation::sourceRoot).containsExactly("components/api", "frontend");
        assertThat(tree.keySet()).contains("components/api/pom.xml",
                        "components/api/.mvn/wrapper/maven-wrapper.properties",
                        "components/api/src/main/java/ar/edu/utn/Main.java",
                        "components/api/src/test/java/ar/edu/utn/visible/GeneratedBugFixPublicTest.java",
                        "components/api/.gitignore", "frontend/package.json", "README.md", ".gitignore")
                .noneMatch(path -> path.equals("pom.xml") || path.startsWith("src/") || path.startsWith(".mvn/"));
        assertThat(tree.get("components/api/src/main/java/ar/edu/utn/Main.java").content())
                .contains("return left - right;");
        assertThat(tree.get(".gitignore").content()).contains("node_modules/", "target/");
        assertThat(tree.get("components/api/.gitignore").content()).contains("target/");
    }

    @Test
    void everySuiteOfTheGradingFileBelongsToOneSelectedComponent() {
        List<WorkspaceFile> tree = seededTree(FrontendKind.TYPESCRIPT);

        SuiteToComponentDerivation.requireAssignedToSelected(tree);
        String grading = tree.stream().filter(file -> "tests/grading.yml".equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElseThrow();
        assertThat(grading).contains("backend: api").contains("frontend: web");
    }

    @Test
    void theDraftOfTheSeedAcceptsTheNewLayoutAndFindsThePrivateClassesOfTheBackend() {
        DraftSnapshot draft = DraftSnapshot.of(seededTree(FrontendKind.TYPESCRIPT));

        assertThat(draft.problems()).isEmpty();
        assertThat(draft.misplacedTests()).isEmpty();
        assertThat(draft.privateClasses()).contains("ar.edu.utn.hidden.GeneratedBugFixTest",
                "ar.edu.utn.hidden.MainTest", "tests/hidden/bug-fix.test.ts");
        assertThat(draft.visibleTests()).extracting(WorkspaceFile::path)
                .contains("components/api/src/test/java/ar/edu/utn/visible/GeneratedBugFixPublicTest.java");
    }

    @Test
    void theDraftStillRefusesATestOutsideTheDeclaredComponentFolders() {
        List<WorkspaceFile> tree = new java.util.ArrayList<>(seededTree(FrontendKind.TYPESCRIPT));
        tree.add(new WorkspaceFile("components/other/src/test/java/ar/edu/utn/Stray.java", "class Stray {}"));
        tree.add(new WorkspaceFile("components/api/src/test/java/../../../../escape/Escape.java", "class Escape {}"));

        assertThat(DraftSnapshot.of(tree).misplacedTests()).containsExactlyInAnyOrder(
                "components/other/src/test/java/ar/edu/utn/Stray.java",
                "components/api/src/test/java/../../../../escape/Escape.java");
    }

    @Test
    void noPrivateFileEndsUpOnTheMainBranch() {
        List<CommitCommand> commands = GradedFrontendBugFixSeed.commands(FrontendKind.TYPESCRIPT, main(), tests());
        CommitCommand onMain = commands.stream()
                .filter(command -> WorkspaceService.MAIN_BRANCH.equals(command.branch())).findFirst().orElseThrow();
        Map<String, WorkspaceFile> mainTree = new LinkedHashMap<>();
        main().forEach(file -> mainTree.put(file.path(), file));
        onMain.deletedPaths().forEach(mainTree::remove);
        onMain.files().forEach(file -> mainTree.put(file.path(), file));

        assertThat(main()).extracting(WorkspaceFile::path).noneMatch(path -> path.startsWith("tests/"));
        assertThat(onMain.files()).extracting(WorkspaceFile::path).noneMatch(path -> path.startsWith("tests/"));
        assertThat(mainTree.keySet()).noneMatch(path -> path.startsWith("tests/"));
        // The attempt repository is generated from this tree, and provisioning refuses a main that holds a path the
        // platform protects, so none of the paths the seed writes may be one.
        assertThat(mainTree.keySet()).noneMatch(path -> WorkspaceService.isPrivateTemplatePath(path, ""));
        CommitCommand onTests = commands.stream()
                .filter(command -> WorkspaceService.TESTS_BRANCH.equals(command.branch())).findFirst().orElseThrow();
        assertThat(onTests.files()).extracting(WorkspaceFile::path).allMatch(path -> path.startsWith("tests/"));
    }

    @Test
    void onlyTheFilesOfTheRootProjectMove() {
        assertThat(List.of("components/api/pom.xml", "frontend/package.json", "tests/grading.yml", "README.md",
                ".gitignore")).noneMatch(GradedFrontendBugFixSeed::movesToBackend);
        assertThat(List.of("pom.xml", "src/main/java/ar/edu/utn/Main.java", ".mvn/wrapper/x"))
                .allMatch(GradedFrontendBugFixSeed::movesToBackend);
    }
}
