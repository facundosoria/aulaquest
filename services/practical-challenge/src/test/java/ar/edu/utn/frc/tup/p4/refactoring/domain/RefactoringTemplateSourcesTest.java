package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringTemplateSourcesTest {

    private static final ProjectLayout LAYOUT = JavaProjectLayout.INSTANCE;

    @Test
    void acceptsTheRootHiddenTestOfAPlainJavaProject() {
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(LAYOUT, "",
                List.of(file("tests/src/test/java/ar/edu/utn/hidden/RegressionTest.java")))).isTrue();
    }

    @Test
    void acceptsTheLegacyHiddenTestOfAPlainJavaProject() {
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(LAYOUT, "",
                List.of(file("src/test/java/ar/edu/utn/hidden/RegressionTest.java")))).isTrue();
    }

    @Test
    void acceptsTheHiddenTestOfTheBackendComponent() {
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(LAYOUT, "components/api",
                List.of(file("tests/components/api/src/test/java/ar/edu/utn/hidden/RegressionTest.java")))).isTrue();
    }

    @Test
    void doesNotAcceptThePrivateTestOfAnotherComponent() {
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(LAYOUT, "components/api",
                List.of(file("tests/components/web/src/test/java/ar/edu/utn/hidden/RegressionTest.java")))).isFalse();
    }

    @Test
    void doesNotTreatTheBackendComponentAsAPrivateTestFolder() {
        // The tests branch starts as a copy of main, so it carries the component the student also receives.
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(LAYOUT, "components/api",
                List.of(file("components/api/pom.xml"),
                        file("components/api/src/main/java/ar/edu/utn/shipping/ShippingCalculator.java"),
                        file("components/api/src/test/java/ar/edu/utn/shipping/ShippingCalculatorTest.java"))))
                .isFalse();
    }

    @Test
    void doesNotAcceptAnUnwrappedHiddenTestUnderTheBackendComponent() {
        // The template save only keeps the unwrapped hidden folder private at the editor root.
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(LAYOUT, "components/api",
                List.of(file("components/api/src/test/java/ar/edu/utn/hidden/RegressionTest.java")))).isFalse();
    }

    @Test
    void acceptsTheJavaScriptHiddenTestOnlyInsideTheTestsFolder() {
        ProjectLayout javascript = JavaScriptProjectLayout.INSTANCE;
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(javascript, "",
                List.of(file("hidden/regression.spec.js")))).isFalse();
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(javascript, "",
                List.of(file("tests/hidden/regression.spec.js")))).isTrue();
    }

    @Test
    void doesNotTreatGradingConfigurationAsARegressionSuite() {
        assertThat(RefactoringTemplateSources.hasPrivateRegressionTest(LAYOUT, "",
                List.of(file("tests/grading.yml"), file("tests/refactoring.yml")))).isFalse();
    }

    @Test
    void requiresTheProductionSourceUnderTheBackendComponent() {
        assertThat(RefactoringTemplateSources.hasProductionSource(LAYOUT, "components/api",
                List.of(file("src/main/java/ar/edu/utn/Main.java")))).isFalse();
        assertThat(RefactoringTemplateSources.hasProductionSource(LAYOUT, "components/api",
                List.of(file("components/api/src/main/java/ar/edu/utn/Main.java")))).isTrue();
    }

    private static WorkspaceFile file(String path) {
        return new WorkspaceFile(path, "content");
    }
}
