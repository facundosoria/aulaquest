package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CompositeProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Completeness and misplaced-test rules resolved against the slots of each
 * language: the Java answers are pinned to the literals they always had, and
 * the plain TypeScript layout adds its own source and configuration requirement.
 */
class ChallengeTemplateContentLanguageTest {

    /** Component root provisioning moves the public tree of a web stack to. */
    private static final String STACK_ROOT = "components/api";

    private static final String EDITOR_ROOT = "";

    private static final ProjectLayout TYPESCRIPT = TypeScriptProjectLayout.INSTANCE;

    private static final ProjectLayout CSHARP = CSharpProjectLayout.INSTANCE;

    private static final ProjectLayout JAVASCRIPT = JavaScriptProjectLayout.INSTANCE;

    private static WorkspaceFile file(String path) {
        return new WorkspaceFile(path, "content");
    }

    private static List<WorkspaceFile> completeCSharp() {
        return new ArrayList<>(List.of(file("src/Exercise/Exercise.csproj"), file("src/Exercise/Solution.cs"),
                file("README.md"), file("global.json"), file("NuGet.Config"),
                file("src/Exercise/packages.lock.json"), file("visible/VisibleTests.csproj"),
                file("visible/packages.lock.json"), file("visible/StudentServiceTests.cs")));
    }

    private static List<WorkspaceFile> hiddenCSharp() {
        return new ArrayList<>(List.of(file("tests/grading.yml"), file("tests/hidden/StudentQueryTests.cs"),
                file("tests/hidden/HiddenTests.csproj"), file("tests/hidden/packages.lock.json")));
    }

    private static List<WorkspaceFile> completeTypeScript() {
        return new ArrayList<>(List.of(file("src/index.ts"), file("package.json"), file("README.md"),
                file("tsconfig.json"), file("tests/grading.yml"), file("tests/hidden/index.test.ts")));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "generated.test.js", "generated.spec.js", "generated.test.mjs", "generated.spec.mjs",
        "generated.test.cjs", "generated.spec.cjs"
    })
    void javaScriptRequiresGradingAndAcceptsEverySandboxTestExtension(String name) {
        List<WorkspaceFile> main = List.of(file("src/index.js"), file("package.json"), file("README.md"));
        List<WorkspaceFile> hidden = List.of(file("tests/grading.yml"), file("tests/hidden/" + name));
        assertTrue(ChallengeTemplateContent.missing(EDITOR_ROOT, main, hidden,
                ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout.INSTANCE).isEmpty());
    }

    @Test
    void anEmptyJavaProjectReportsTheProductionSourceRootAndTheOtherSlots() {
        List<String> missing = ChallengeTemplateContent.missing(EDITOR_ROOT, List.of(), List.of(), (ar.edu.utn.frc.tup
                .p4.enums.ChallengeType) null, JavaProjectLayout.INSTANCE);

        assertEquals(List.of("src/main/java/", "pom.xml", "README.md", "tests/grading.yml",
                "tests/src/test/java/ar/edu/utn/hidden/"), missing);
    }

    @Test
    void theJavaLayoutRequiresNoAdditionalFile() {
        assertTrue(JavaProjectLayout.INSTANCE.additionalRequiredFiles().isEmpty());
    }

    @Test
    void anEmptyTypeScriptProjectNamesEveryRequiredPiece() {
        List<String> missing = ChallengeTemplateContent.missing(EDITOR_ROOT, List.of(), List.of(),
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, TYPESCRIPT);

        assertEquals(List.of("src/index.ts", "package.json", "README.md", "tsconfig.json",
                "tests/grading.yml", "tests/hidden/"), missing);
    }

    @Test
    void aNodeProjectRequiresSandboxExecutionSettings() {
        List<WorkspaceFile> javascript = List.of(file("src/index.js"), file("package.json"), file("README.md"),
                file("tests/hidden/index.spec.js"), file("visible/index.test.js"));

        assertEquals(List.of("tests/grading.yml"), ChallengeTemplateContent.missing(EDITOR_ROOT, javascript, javascript,
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null,
                ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout.INSTANCE));
    }

    @Test
    void aJavaProjectStillNeedsTheExecutionSettingsFile() {
        List<WorkspaceFile> java = List.of(file("src/main/java/ar/edu/utn/Main.java"), file("pom.xml"),
                file("README.md"), file("tests/src/test/java/ar/edu/utn/hidden/MainTest.java"));

        assertEquals(List.of("tests/grading.yml"), ChallengeTemplateContent.missing(EDITOR_ROOT, java, java,
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, JavaProjectLayout.INSTANCE));
    }

    @Test
    void aCompleteTypeScriptProjectIsComplete() {
        List<WorkspaceFile> files = completeTypeScript();

        assertTrue(ChallengeTemplateContent.missing(EDITOR_ROOT, files, files,
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, TYPESCRIPT).isEmpty());
    }

    @Test
    void eachAdditionalFileIsRequiredOnItsOwn() {
        for (String required : TYPESCRIPT.additionalRequiredFiles()) {
            List<WorkspaceFile> files = completeTypeScript();
            files.removeIf(candidate -> candidate.path().equals(required));

            assertEquals(List.of(required), ChallengeTemplateContent.missing(EDITOR_ROOT, files, files,
                    (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, TYPESCRIPT));
        }
    }

    @Test
    void anAdditionalFileIsResolvedFromTheEditorRoot() {
        List<WorkspaceFile> files = new ArrayList<>();
        for (WorkspaceFile candidate : completeTypeScript()) {
            files.add(candidate.path().startsWith("tests/") ? candidate : file("template/" + candidate.path()));
        }
        files.removeIf(candidate -> candidate.path().equals("template/tsconfig.json"));

        assertEquals(List.of("template/tsconfig.json"), ChallengeTemplateContent.missing("template", files, files,
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, TYPESCRIPT));
    }

    @Test
    void aJavaProjectIsNotAskedForAngularFiles() {
        List<WorkspaceFile> java = List.of(file("src/main/java/ar/edu/utn/Main.java"), file("pom.xml"),
                file("README.md"), file("tests/grading.yml"),
                file("tests/src/test/java/ar/edu/utn/hidden/MainTest.java"));

        assertTrue(ChallengeTemplateContent.missing(EDITOR_ROOT, java, java,
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, JavaProjectLayout.INSTANCE).isEmpty());
    }

    @Test
    void javaPublicTestSourcesAnywhereUnderTheSourceTestRootAreAllowed() {
        List<WorkspaceFile> files = List.of(file("src/main/java/ar/edu/utn/Main.java"),
                file("src/test/java/ar/edu/utn/visible/CaseTest.java"),
                file("src/test/java/ar/edu/utn/other/LeakTest.java"),
                file("src/test/java/com/acme/OtherTest.java"),
                file("src/test/java/com/acme/Support.java"),
                file("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java"));

        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files).isEmpty());
        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files,
                JavaProjectLayout.INSTANCE).isEmpty());
    }

    @Test
    void javaTestSourcesOutsideTheSourceTestRootAreStillRejected() {
        List<WorkspaceFile> files = List.of(file("src/main/java/ar/edu/utn/Main.java"),
                file("src/main/java/com/acme/LeakTest.java"), file("root/LeakTest.java"));

        assertEquals(List.of("src/main/java/com/acme/LeakTest.java", "root/LeakTest.java"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files));
        assertEquals(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, JavaProjectLayout.INSTANCE));
    }

    @Test
    void legacyJavaPublicAndPrivateTestDirectoriesKeepTheirOldTolerance() {
        List<WorkspaceFile> files = List.of(file("tests/private/HiddenTest.java"),
                file("tests/public/PublicTest.java"));

        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files,
                JavaProjectLayout.INSTANCE).isEmpty());
    }

    @Test
    void aSpecOutsideTheTestsTreeIsRejectedForTypeScript() {
        List<WorkspaceFile> files = List.of(file("src/index.spec.ts"),
                file("src/index.ts"), file("visible/ok.spec.ts"), file("tests/hidden/hidden.spec.ts"));

        assertEquals(List.of("src/index.spec.ts"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, TYPESCRIPT));
    }

    @Test
    void aTypeScriptProjectIsNotJudgedWithJavaPaths() {
        List<WorkspaceFile> files = List.of(file("src/test/java/ar/edu/utn/other/LeakTest.java"));

        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, TYPESCRIPT).isEmpty());
    }

    @Test
    void aComposedAngularProjectRequiresBothJavaAndFrontendSlots() {
        CompositeProjectLayout composed = CompositeProjectLayout.forKind(JavaProjectLayout.INSTANCE,
                FrontendKind.ANGULAR);
        List<WorkspaceFile> files = new ArrayList<>(List.of(
                file("src/main/java/ar/edu/utn/Main.java"), file("pom.xml"), file("README.md"),
                file("tests/grading.yml"), file("tests/src/test/java/ar/edu/utn/hidden/MainTest.java"),
                file("frontend/src/app.component.ts"), file("frontend/package.json"),
                file("frontend/README.md"), file("frontend/package-lock.json"), file("frontend/angular.json"),
                file("frontend/tsconfig.json"), file("frontend/tsconfig.app.json"),
                file("frontend/proxy.conf.js"), file("frontend/src/main.ts")));

        assertTrue(ChallengeTemplateContent.missing(EDITOR_ROOT, files, files,
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, composed.backend(), FrontendKind.ANGULAR).isEmpty());

        files.removeIf(candidate -> candidate.path().equals("frontend/package.json"));
        assertEquals(List.of("frontend/package.json"), ChallengeTemplateContent.missing(EDITOR_ROOT, files, files,
                (ar.edu.utn.frc.tup.p4.enums.ChallengeType) null, composed.backend(), FrontendKind.ANGULAR));
    }

    @Test
    void aComposedFrontendRejectsTestsOutsideItsVisibleDirectory() {
        CompositeProjectLayout composed = CompositeProjectLayout.forKind(JavaProjectLayout.INSTANCE,
                FrontendKind.ANGULAR);
        List<WorkspaceFile> files = List.of(file("frontend/src/app/app.component.spec.ts"),
                file("frontend/src/app.component.ts"), file("frontend/visible/ok.spec.ts"));

        assertEquals(List.of("frontend/src/app/app.component.spec.ts"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, composed));
    }

    @Test
    void aCSharpProjectKeepsVisibleTestsPublicAndHiddenTestsOnTheTestsBranch() {
        List<WorkspaceFile> main = completeCSharp();
        List<WorkspaceFile> hidden = hiddenCSharp();
        List<WorkspaceFile> payload = new ArrayList<>(main);
        payload.addAll(hidden);

        assertTrue(ChallengeTemplateContent.missing(EDITOR_ROOT, main, hidden, CSHARP).isEmpty());
        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, payload, CSHARP).isEmpty());
    }

    @Test
    void aComposedCSharpStackAcceptsItsPrivateProjectUnderTheSelectedComponent() {
        List<WorkspaceFile> main = underStackRoot(completeCSharp());
        List<WorkspaceFile> hidden = new ArrayList<>(List.of(file("tests/grading.yml"),
                new WorkspaceFile("tests/composition-evaluation.json",
                        "{\"composition_version\": 2, \"selected_components\": [\"api\"], \"components\": []}"),
                file("tests/components/api/hidden/StudentQueryTests.cs"),
                file("tests/components/api/hidden/HiddenTests.csproj"),
                file("tests/components/api/hidden/packages.lock.json")));

        assertTrue(ChallengeTemplateContent.missing(EDITOR_ROOT, STACK_ROOT, main, hidden, null, CSHARP,
                FrontendKind.NONE).isEmpty());

        hidden.removeIf(found -> found.path().endsWith("HiddenTests.csproj"));
        assertEquals(List.of("tests/hidden/HiddenTests.csproj"), ChallengeTemplateContent.missing(EDITOR_ROOT,
                STACK_ROOT, main, hidden, null, CSHARP, FrontendKind.NONE));
    }

    private static List<WorkspaceFile> underStackRoot(List<WorkspaceFile> files) {
        return new ArrayList<>(files.stream().map(found -> file(STACK_ROOT + "/" + found.path())).toList());
    }

    @Test
    void aStackProjectIsCompleteUnderItsComponentRootWithItsPrivatePiecesOnTheTestsBranch() {
        List<WorkspaceFile> main = underStackRoot(completeCSharp());
        List<WorkspaceFile> hidden = hiddenCSharp();
        List<WorkspaceFile> payload = new ArrayList<>(main);
        payload.addAll(hidden);

        assertTrue(ChallengeTemplateContent.missing(EDITOR_ROOT, STACK_ROOT, main, hidden, null, CSHARP,
                FrontendKind.NONE).isEmpty());
        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, STACK_ROOT, payload, CSHARP,
                FrontendKind.NONE).isEmpty());
    }

    @Test
    void aStackProjectIsNamedUnderItsComponentRootWhenAPieceIsMissing() {
        List<WorkspaceFile> main = underStackRoot(completeCSharp());
        main.removeIf(found -> found.path().endsWith("VisibleTests.csproj"));

        assertEquals(List.of(STACK_ROOT + "/visible/VisibleTests.csproj"), ChallengeTemplateContent.missing(
                EDITOR_ROOT, STACK_ROOT, main, hiddenCSharp(), null, CSHARP, FrontendKind.NONE));
    }

    @Test
    void aFrontendStaysAtTheEditorRootWhenTheBackendIsAStack() {
        List<WorkspaceFile> main = underStackRoot(completeCSharp());

        List<String> missing = ChallengeTemplateContent.missing(EDITOR_ROOT, STACK_ROOT, main, hiddenCSharp(), null,
                CSHARP, FrontendKind.TYPESCRIPT);

        assertTrue(missing.stream().anyMatch(path -> path.startsWith(CompositeProjectLayout.FRONTEND_PREFIX + "/")));
        assertTrue(missing.stream().noneMatch(path -> path.startsWith(STACK_ROOT + "/")));
    }

    @Test
    void aStackRejectsTheTestsVisibleFolderAndAHiddenTestCopiedIntoTheProject() {
        List<WorkspaceFile> payload = underStackRoot(completeCSharp());
        payload.add(file("tests/visible/StudentServiceTests.cs"));
        payload.add(file(STACK_ROOT + "/tests/hidden/StudentQueryTests.cs"));

        assertEquals(List.of("tests/visible/StudentServiceTests.cs", STACK_ROOT + "/tests/hidden/StudentQueryTests.cs"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, STACK_ROOT, payload, CSHARP,
                        FrontendKind.NONE));
    }

    /**
     * Synthetic paths copied from the incident tree, not remote content: the
     * branch split treats every {@code tests/} path as private, while the save
     * payload rule rejects a test source authored under {@code tests/visible/}.
     */
    @Test
    void theIncidentTestsVisiblePathIsPrivateForTheBranchAndRejectedInThePayload() {
        List<WorkspaceFile> main = completeCSharp();
        List<WorkspaceFile> hidden = hiddenCSharp();
        hidden.add(file("tests/visible/StudentServiceTests.cs"));
        hidden.add(file("tests/visible/Exercise.VisibleTests.csproj"));
        hidden.add(file("tests/visible/packages.lock.json"));
        hidden.add(file("tests/reference/src/Exercise/Students/StudentService.cs"));
        List<WorkspaceFile> payload = new ArrayList<>(main);
        payload.addAll(hidden);

        assertTrue(WorkspaceService.isHiddenTestPath("tests/visible/StudentServiceTests.cs", EDITOR_ROOT));
        assertEquals(List.of("tests/visible/StudentServiceTests.cs"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, payload, CSHARP));
    }

    @Test
    void cSharpKeepsVisibleTestsPublicAndTestsUnderTestsPrivate() {
        List<WorkspaceFile> files = List.of(file("src/Exercise/Solution.cs"),
                file("visible/StudentServiceTests.cs"), file("tests/hidden/StudentQueryTests.cs"),
                file("tests/visible/StudentServiceTests.cs"), file("src/Exercise/LeakedTests.cs"));

        assertEquals(List.of("tests/visible/StudentServiceTests.cs", "src/Exercise/LeakedTests.cs"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, CSHARP));
    }

    @Test
    void javaScriptKeepsVisibleTestsPublicAndTestsUnderTestsPrivate() {
        List<WorkspaceFile> files = List.of(file("src/index.js"), file("visible/index.test.js"),
                file("tests/hidden/index.spec.js"), file("tests/visible/index.spec.js"),
                file("src/index.spec.js"), file("lib/index.test.mjs"));

        assertEquals(List.of("tests/visible/index.spec.js", "src/index.spec.js", "lib/index.test.mjs"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, JAVASCRIPT));
    }

    @Test
    void eachLanguageKeepsItsEstablishedVisibleScaffoldAndHiddenRoot() {
        assertEquals("src/test/java/ar/edu/utn/visible", JavaProjectLayout.INSTANCE.visibleTestsDirectory());
        assertEquals("visible", CSHARP.visibleTestsDirectory());
        assertEquals("tests/hidden", CSHARP.hiddenTestsRoot());
        assertEquals("visible", JAVASCRIPT.visibleTestsDirectory());
        assertEquals("tests/hidden", JAVASCRIPT.hiddenTestsRoot());
        assertEquals("visible", TYPESCRIPT.visibleTestsDirectory());
        assertEquals("tests/hidden", TYPESCRIPT.hiddenTestsRoot());
    }

    /**
     * Regression: the generated composed template keeps the starter hidden test of each component under
     * {@code tests/components/<id>/}, which the save validator used to reject as a test outside the admitted folders.
     */
    @Test
    void aGeneratedComponentStarterUnderTheTestsComponentsFolderIsNotMisplaced() {
        List<WorkspaceFile> payload = underStackRoot(completeCSharp());
        payload.add(file("tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java"));
        payload.add(file("tests/components/api/hidden/api-starter.test.js"));

        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, STACK_ROOT, payload, CSHARP,
                FrontendKind.NONE).isEmpty());
        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, STACK_ROOT, payload,
                JavaProjectLayout.INSTANCE, FrontendKind.NONE).isEmpty());
    }

    @Test
    void aTestCopiedIntoTheComponentFolderOrOutsideTheTestsComponentsFolderIsStillMisplaced() {
        List<WorkspaceFile> payload = new ArrayList<>();
        payload.add(file(STACK_ROOT + "/tests/components/api/StarterTest.java"));
        payload.add(file("tests/componentsX/api/StarterTest.java"));

        assertEquals(List.of(STACK_ROOT + "/tests/components/api/StarterTest.java",
                "tests/componentsX/api/StarterTest.java"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, STACK_ROOT, payload,
                        JavaProjectLayout.INSTANCE, FrontendKind.NONE));
    }

    @ParameterizedTest
    @EnumSource(value = FrontendKind.class, names = {"ANGULAR", "TYPESCRIPT", "JAVASCRIPT"})
    void aComponentStarterUnderTheTestsComponentsFolderIsNotMisplacedNextToAFrontend(FrontendKind kind) {
        List<WorkspaceFile> files = List.of(
                file("tests/components/typescript-frontend/tests/hidden/typescript-frontend-starter.test.ts"),
                file("tests/components/javascript-backend/hidden/javascript-backend-starter.test.js"),
                file("tests/components/web/tests/hidden/x.spec.ts"));

        assertTrue(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, JavaProjectLayout.INSTANCE, kind)
                .isEmpty());
    }

    @Test
    void aFrontendTestOutsideTheTestsComponentsFolderIsStillMisplaced() {
        List<WorkspaceFile> files = List.of(
                file("tests/componentsX/web/a.test.ts"),
                file("frontend/tests/components/web/a.test.ts"),
                file("frontend/src/app/app.component.spec.ts"));

        assertEquals(List.of("tests/componentsX/web/a.test.ts",
                "frontend/tests/components/web/a.test.ts",
                "frontend/src/app/app.component.spec.ts"),
                ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files, JavaProjectLayout.INSTANCE,
                        FrontendKind.ANGULAR));
    }

    @ParameterizedTest
    @EnumSource(value = FrontendKind.class, names = {"ANGULAR", "TYPESCRIPT", "JAVASCRIPT"})
    void aComponentStarterUnderTheTestsComponentsFolderWithNonBlankEditorRoot(FrontendKind kind) {
        String editorRoot = "repo";
        String bareTest = kind == FrontendKind.JAVASCRIPT
                ? "tests/components/javascript-backend/hidden/javascript-backend-starter.test.js"
                : "tests/components/typescript-frontend/tests/hidden/typescript-frontend-starter.test.ts";
        List<WorkspaceFile> files = List.of(
                file("repo/tests/components/typescript-frontend/tests/hidden/typescript-frontend-starter.test.ts"),
                file("repo/tests/components/javascript-backend/hidden/javascript-backend-starter.test.js"),
                file("repo/tests/components/web/tests/hidden/x.spec.ts"),
                file(bareTest));

        assertEquals(List.of(bareTest),
                ChallengeTemplateContent.misplacedTestSources(editorRoot, files, JavaProjectLayout.INSTANCE, kind));
    }

    /**
     * Regression: the Add component dialog scaffolds the visible test of a second component under its own root, which
     * the save validator used to refuse because only the backend that owns the layout had public tests.
     */
    @Test
    void theVisibleTestOfASecondComponentIsAdmittedUnderItsRootButItsHiddenClassIsNot() {
        List<WorkspaceFile> payload = underStackRoot(completeCSharp());
        String visible = "components/billing/src/test/java/ar/edu/utn/visible/BillingTest.java";
        String hidden = "components/billing/src/test/java/ar/edu/utn/hidden/BillingHiddenTest.java";
        String outside = "src/test/java/ar/edu/utn/visible/LeakedTest.java";
        payload.add(file(visible));
        payload.add(file(hidden));
        payload.add(file(outside));

        assertEquals(List.of(visible, hidden, outside), ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT,
                STACK_ROOT, payload, JavaProjectLayout.INSTANCE, FrontendKind.NONE).stream()
                .filter(path -> !path.startsWith(STACK_ROOT + "/")).toList());
        assertEquals(List.of(hidden, outside), ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, STACK_ROOT,
                payload, JavaProjectLayout.INSTANCE, FrontendKind.NONE, List.of("components/billing")).stream()
                .filter(path -> !path.startsWith(STACK_ROOT + "/")).toList());
    }

    private static CompositionDocument composition(String technology, ExecutionFunction function, String root) {
        return new CompositionDocument(1, 1, List.of(new CompositionDocument.Component("c", technology,
                technology + "-rt", function, ExecutionMode.HTTP_SERVICE, root, List.of(), List.of(), List.of(),
                null, null)));
    }

    private static List<String> misplacedWith(List<WorkspaceFile> payload, CompositionDocument composition,
            FrontendKind kind) {
        return ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, EDITOR_ROOT, payload,
                JavaProjectLayout.INSTANCE, kind, List.of(), composition);
    }

    @Test
    void theVisibleTestOfATypeScriptComponentAtAnyRootIsAdmittedByTheCompositionOfTheResultingTree() {
        List<WorkspaceFile> payload = List.of(file("probets/visible/x.test.ts"), file("web/visible/y.test.ts"));
        CompositionDocument typescript = composition("typescript", ExecutionFunction.FRONTEND, "probets");

        assertEquals(List.of("probets/visible/x.test.ts", "web/visible/y.test.ts"),
                misplacedWith(payload, null, FrontendKind.ANGULAR));
        assertEquals(List.of("web/visible/y.test.ts"), misplacedWith(payload, typescript, FrontendKind.ANGULAR));
    }

    @Test
    void theVisibleTestsOfSpringBootAndAspNetComponentsAreAdmittedUnderTheirOwnRoots() {
        List<WorkspaceFile> payload = List.of(
                file("components/probe1/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java"),
                file("components/probe2/visible/StudentServiceTests.cs"));
        CompositionDocument java = composition("java", ExecutionFunction.BACKEND, "components/probe1");
        CompositionDocument both = new CompositionDocument(1, 1, List.of(java.components().get(0),
                composition("csharp", ExecutionFunction.BACKEND, "components/probe2").components().get(0)));

        assertEquals(List.of(
                "components/probe1/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java"),
                misplacedWith(payload, null, FrontendKind.NONE));
        assertTrue(misplacedWith(payload, java, FrontendKind.NONE).isEmpty());
        assertTrue(misplacedWith(payload, both, FrontendKind.NONE).isEmpty());
    }

    @Test
    void aTestOutsideEveryVisibleFolderOfTheCompositionIsStillMisplaced() {
        List<WorkspaceFile> payload = List.of(
                file("x/tests/a.test.ts"),
                file("x/src/a.test.ts"),
                file("components/x/src/main/java/ar/edu/utn/FooTest.java"),
                file("components/x/src/test/java/ar/edu/utn/hidden/LeakedTest.java"),
                file("x/visible/../src/b.test.ts"));
        CompositionDocument typescript = composition("typescript", ExecutionFunction.FRONTEND, "x");
        CompositionDocument java = composition("java", ExecutionFunction.BACKEND, "components/x");

        assertEquals(List.of("x/tests/a.test.ts", "x/src/a.test.ts", "x/visible/../src/b.test.ts"),
                misplacedWith(payload, typescript, FrontendKind.ANGULAR).stream()
                        .filter(path -> path.endsWith(".ts")).toList());
        assertEquals(List.of("components/x/src/main/java/ar/edu/utn/FooTest.java",
                "components/x/src/test/java/ar/edu/utn/hidden/LeakedTest.java"),
                misplacedWith(payload, java, FrontendKind.NONE));
    }

    @Test
    void aDotRootComponentNeverAdmitsTheWholeRepository() {
        List<WorkspaceFile> payload = List.of(file("anywhere/a.test.ts"), file("src/a.test.ts"));
        CompositionDocument dot = composition("typescript", ExecutionFunction.FRONTEND, ".");

        assertEquals(List.of("anywhere/a.test.ts", "src/a.test.ts"), misplacedWith(payload, dot, FrontendKind.ANGULAR));
    }
}
