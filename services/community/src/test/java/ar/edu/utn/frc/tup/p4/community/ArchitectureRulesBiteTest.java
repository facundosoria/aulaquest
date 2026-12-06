package ar.edu.utn.frc.tup.p4.community;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

/**
 * Meta-test: the shared rules must fail on code that really violates them. The fixtures
 * ({@code ..fixture} sub-packages under src/test) are deliberately wrong; the real
 * {@code ArchitectureTest} never sees them because it skips test classes.
 */
class ArchitectureRulesBiteTest {

    private static final String BASE = "ar.edu.utn.frc.tup.p4.community.";

    private static final JavaClasses FIXTURES = new ClassFileImporter().importPackages(
            BASE + "controllers.fixture", BASE + "repositories.fixture",
            BASE + "shared.fixture", BASE + "cohorts.fixture");

    private static void assertViolated(final ArchRule rule) {
        assertThatThrownBy(() -> rule.check(FIXTURES)).isInstanceOf(AssertionError.class);
    }

    @Test
    void controllersUsingRepositoriesAreDetected() {
        assertViolated(ArchitectureRules.CONTROLLERS_DO_NOT_USE_REPOSITORIES);
    }

    @Test
    void sharedDependingOnAFeatureIsDetected() {
        assertViolated(ArchitectureRules.SHARED_DOES_NOT_DEPEND_ON_FEATURES);
    }
}
