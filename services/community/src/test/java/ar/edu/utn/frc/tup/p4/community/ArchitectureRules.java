package ar.edu.utn.frc.tup.p4.community;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

import com.tngtech.archunit.lang.ArchRule;

/** Architecture rules, shared by {@link ArchitectureTest} and {@link ArchitectureRulesBiteTest}. */
public final class ArchitectureRules {

    /** Controllers talk to services, never to repositories. */
    public static final ArchRule CONTROLLERS_DO_NOT_USE_REPOSITORIES = noClasses()
            .that().resideInAPackage("..controllers..")
            .should().dependOnClassesThat().resideInAPackage("..repositories..")
            .allowEmptyShould(true);

    /** Shared code is feature-agnostic: it never depends on a feature package. */
    public static final ArchRule SHARED_DOES_NOT_DEPEND_ON_FEATURES = noClasses()
            .that().resideInAPackage("..shared..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..community.cohorts..", "..community.forums..", "..community.posts..",
                    "..community.votes..", "..community.moderation..", "..community.storage..",
                    "..community.integration..")
            .allowEmptyShould(true);

    /** Constructor injection only. */
    public static final ArchRule NO_FIELD_INJECTION = noFields()
            .should().beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
            .allowEmptyShould(true);

    /** Repositories sit below services and controllers. */
    public static final ArchRule REPOSITORIES_DO_NOT_DEPEND_ON_UPPER_LAYERS = noClasses()
            .that().resideInAPackage("..repositories..")
            .should().dependOnClassesThat().resideInAnyPackage("..services..", "..controllers..")
            .allowEmptyShould(true);

    /** Entities are plain persistence models, free of Spring. */
    public static final ArchRule ENTITIES_DO_NOT_DEPEND_ON_SPRING = noClasses()
            .that().resideInAPackage("..entities..")
            .should().dependOnClassesThat().resideInAPackage("org.springframework..")
            .allowEmptyShould(true);

    private ArchitectureRules() {
    }
}
