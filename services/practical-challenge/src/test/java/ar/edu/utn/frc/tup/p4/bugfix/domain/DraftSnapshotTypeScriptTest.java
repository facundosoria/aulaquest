package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A bug-fixing draft read with the TypeScript layout: production in {@code src/}, visible tests in {@code visible/},
 * private tests in {@code tests/hidden/}, as the base template of the language ships them.
 */
class DraftSnapshotTypeScriptTest {

    private static final DraftLayout TS = DraftLayout.of(TypeScriptProjectLayout.INSTANCE);

    private static final WorkspaceFile SOURCE = new WorkspaceFile("src/index.ts", "export const a = 1;");
    private static final WorkspaceFile PACKAGE = new WorkspaceFile("package.json", "{}");
    private static final WorkspaceFile TSCONFIG = new WorkspaceFile("tsconfig.json", "{}");
    private static final WorkspaceFile VISIBLE = new WorkspaceFile("visible/index.test.ts", "it('a', () => {});");
    private static final WorkspaceFile HIDDEN = new WorkspaceFile("tests/hidden/index.test.ts", "it('b', () => {});");
    private static final WorkspaceFile REFERENCE = new WorkspaceFile("tests/reference/index.ts", "export const a = 2;");
    private static final WorkspaceFile GRADING = new WorkspaceFile("tests/grading.yml", "profile: node22-vitest");

    private static DraftSnapshot draft(WorkspaceFile... files) {
        return DraftSnapshot.of(TS, List.of(files));
    }

    @Test
    void splitsADraftByTheRolesOfTheTypeScriptTemplate() {
        DraftSnapshot draft = draft(SOURCE, PACKAGE, TSCONFIG, VISIBLE, HIDDEN, REFERENCE, GRADING);

        assertThat(draft.production()).containsExactly(SOURCE, PACKAGE, TSCONFIG);
        assertThat(draft.visibleTests()).containsExactly(VISIBLE);
        assertThat(draft.privateTests()).containsExactly(HIDDEN, REFERENCE, GRADING);
        assertThat(draft.problems()).isEmpty();
        assertThat(draft.misplacedTests()).isEmpty();
    }

    @Test
    void namesAPrivateSuiteByTheFileTheRunnerReports() {
        DraftSnapshot draft = draft(SOURCE, VISIBLE, HIDDEN, REFERENCE, GRADING);

        assertThat(draft.privateClasses()).containsExactly("hidden/index.test.ts");
    }

    @Test
    void doesNotCountTheReferenceSolutionOrTheGradingFileAsAPrivateTest() {
        DraftSnapshot draft = draft(SOURCE, VISIBLE, REFERENCE, GRADING);

        assertThat(draft.privateClasses()).isEmpty();
        assertThat(draft.problems()).contains("tests/hidden/ (at least one private test)");
    }

    @Test
    void namesWhatATypeScriptDraftStillLacks() {
        assertThat(draft(VISIBLE).problems()).containsExactlyInAnyOrder(
                "at least one production TypeScript source", "tests/hidden/ (at least one private test)",
                "tests/grading.yml");
    }

    @Test
    void asksForAGradingFileWithContent() {
        assertThat(draft(SOURCE, HIDDEN, new WorkspaceFile("tests/grading.yml", " ")).problems())
                .containsExactly("tests/grading.yml");
    }

    @Test
    void refusesAVisibleTestOutsideTheVisibleFolder() {
        WorkspaceFile stray = new WorkspaceFile("src/index.test.ts", "it('c', () => {});");

        DraftSnapshot draft = draft(SOURCE, stray, HIDDEN, GRADING);

        assertThat(draft.problems()).contains("test source outside visible: src/index.test.ts");
        assertThat(draft.misplacedTests()).containsExactly("src/index.test.ts");
    }

    @Test
    void acceptsTestsInTheVisibleFolderAndInTheHiddenFolderAndNowhereElse() {
        WorkspaceFile nestedVisible = new WorkspaceFile("visible/utils/math.test.ts", "x");
        WorkspaceFile otherPrivate = new WorkspaceFile("tests/other/extra.test.ts", "x");

        DraftSnapshot draft = draft(SOURCE, VISIBLE, nestedVisible, HIDDEN, otherPrivate, GRADING);

        assertThat(draft.misplacedTests()).containsExactly("tests/other/extra.test.ts");
    }

    @Test
    void alwaysRefusesAPathThatClimbsOutOfTheFolderItStartsIn() {
        WorkspaceFile viaVisible = new WorkspaceFile("visible/../src/x.test.ts", "x");
        WorkspaceFile viaHidden = new WorkspaceFile("tests/hidden/../../src/y.test.ts", "y");

        DraftSnapshot draft = draft(SOURCE, VISIBLE, HIDDEN, viaVisible, viaHidden, GRADING);

        assertThat(draft.misplacedTests()).containsExactlyInAnyOrder(
                "visible/../src/x.test.ts", "tests/hidden/../../src/y.test.ts");
    }

    @Test
    void readsABackslashPathLikeASlashPath() {
        DraftSnapshot draft = draft(SOURCE, new WorkspaceFile("visible\\index.test.ts", "x"), HIDDEN, GRADING);

        assertThat(draft.visibleTests()).extracting(WorkspaceFile::path).containsExactly("visible/index.test.ts");
        assertThat(draft.misplacedTests()).isEmpty();
    }

    @Test
    void doesNotReadJavaTestsAsTypeScriptOnes() {
        WorkspaceFile javaTest = new WorkspaceFile("src/test/java/ar/edu/utn/MainTest.java", "class MainTest {}");

        DraftSnapshot draft = draft(SOURCE, javaTest);

        assertThat(draft.production()).contains(javaTest);
        assertThat(draft.misplacedTests()).isEmpty();
    }

    @Test
    void classifiesTypeScriptPathsByTheLayout() {
        assertThat(DraftPathClassifier.isTestInput(TS, "visible/index.test.ts")).isTrue();
        assertThat(DraftPathClassifier.isTestInput(TS, "tests/reference/index.ts")).isTrue();
        assertThat(DraftPathClassifier.isTestInput(TS, "src/index.spec.ts")).isTrue();
        assertThat(DraftPathClassifier.isTestInput(TS, "src/index.ts")).isFalse();
        assertThat(DraftPathClassifier.isTestInput(TS, "src/tests/helper.ts")).isFalse();
        assertThat(DraftPathClassifier.isProductionSource(TS, "src/index.ts")).isTrue();
        assertThat(DraftPathClassifier.isProductionSource(TS, "src/index.test.ts")).isFalse();
        assertThat(DraftPathClassifier.isProductionSource(TS, "package.json")).isFalse();
        assertThat(DraftPathClassifier.isProductionSource(TS, "src/Main.java")).isFalse();
        assertThat(DraftPathClassifier.isProductionSource(TS, null)).isFalse();
    }

    @Test
    void keepsJavaPathsOutOfTheTypeScriptClassification() {
        assertThat(DraftPathClassifier.isProductionJava("src/main/java/Main.java")).isTrue();
        assertThat(DraftPathClassifier.isProductionJava("src/index.ts")).isFalse();
        assertThat(DraftPathClassifier.isTestInput("visible/index.test.ts")).isFalse();
    }

    @Test
    void describesBothLayoutsWithTheirOwnRoots() {
        assertThat(TS.privateRoot()).isEqualTo("tests/hidden/");
        assertThat(TS.publicRoot()).isEqualTo("visible/");
        assertThat(TS.sourceLabel()).isEqualTo("TypeScript");
        assertThat(TS.componentPublicRoot("components/web")).isEqualTo("components/web/visible/");

        DraftLayout java = DraftLayout.of(JavaProjectLayout.INSTANCE);
        assertThat(java).isSameAs(DraftLayout.JAVA);
        assertThat(java.privateRoot()).isEqualTo("tests/src/test/java/");
        assertThat(java.publicRoot()).isEqualTo("src/test/java/");
        assertThat(java.sourceLabel()).isEqualTo("Java");
        assertThat(java.privateSuiteName("tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java"))
                .isEqualTo("ar.edu.utn.hidden.MainHiddenTest");
        assertThat(java.privateSuiteName("tests/hidden/index.test.ts")).isNull();
    }

    @Test
    void aSnapshotBuiltWithoutALayoutIsJava() {
        DraftSnapshot draft = new DraftSnapshot(List.of(), List.of(), List.of(), List.of(), "digest", null);

        assertThat(draft.layout()).isSameAs(DraftLayout.JAVA);
    }
}
