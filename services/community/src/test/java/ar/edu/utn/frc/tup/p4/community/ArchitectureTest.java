package ar.edu.utn.frc.tup.p4.community;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Architecture rules every feature must respect. Most packages are still empty,
 * so each rule allows an empty match: it starts biting as soon as code lands.
 * Most rules live in {@link ArchitectureRules}, where a meta-test proves they bite.
 */
@AnalyzeClasses(packages = "ar.edu.utn.frc.tup.p4.community", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule CONTROLLERS_DO_NOT_USE_REPOSITORIES = ArchitectureRules.CONTROLLERS_DO_NOT_USE_REPOSITORIES;

    @ArchTest
    static final ArchRule SHARED_DOES_NOT_DEPEND_ON_FEATURES = ArchitectureRules.SHARED_DOES_NOT_DEPEND_ON_FEATURES;

    @ArchTest
    static final ArchRule NO_FIELD_INJECTION = ArchitectureRules.NO_FIELD_INJECTION;

    @ArchTest
    static final ArchRule REPOSITORIES_DO_NOT_DEPEND_ON_UPPER_LAYERS =
            ArchitectureRules.REPOSITORIES_DO_NOT_DEPEND_ON_UPPER_LAYERS;

    @ArchTest
    static final ArchRule ENTITIES_DO_NOT_DEPEND_ON_SPRING = ArchitectureRules.ENTITIES_DO_NOT_DEPEND_ON_SPRING;

    /**
     * Feature code reaches integration only through the feature's service interfaces:
     * outside {@code ..services..} nothing in a feature may touch {@code ..integration..}.
     */
    @ArchTest
    static final ArchRule FEATURES_USE_INTEGRATION_ONLY_THROUGH_SERVICES = noClasses()
            .that().resideInAnyPackage(
                    "..community.cohorts..", "..community.forums..", "..community.posts..",
                    "..community.votes..", "..community.moderation..", "..community.storage..")
            .and().resideOutsideOfPackage("..services..")
            .should().dependOnClassesThat().resideInAPackage("..community.integration..")
            .allowEmptyShould(true);
}
