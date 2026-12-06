package com.utn.socialnotifications.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spring applies {@code @Transactional} through a proxy that is a subclass of the bean, so a
 * {@code final} class or a {@code final} method cannot carry it. A class that breaks this compiles and
 * passes the unit tests, and only fails when the context starts, which for a bean that exists only under
 * a profile (the {@code kafka} one, which production activates) means the first real boot.
 */
@AnalyzeClasses(packages = "com.utn.socialnotifications", importOptions = ImportOption.DoNotIncludeTests.class)
@SuppressWarnings("PMD.CommentSize")
class SpringProxyArchitectureTest {

    /** Classes that declare at least one transactional method. */
    private static final DescribedPredicate<JavaClass> HAS_TRANSACTIONAL_METHODS =
            new DescribedPredicate<>("have a method annotated with @Transactional") {
                @Override
                public boolean test(final JavaClass type) {
                    return type.getMethods().stream().anyMatch(method -> method.isAnnotatedWith(Transactional.class));
                }
            };

    @ArchTest
    static final ArchRule aTransactionalClassCanBeProxied =
            classes().that().areAnnotatedWith(Transactional.class)
                    .should().notHaveModifier(JavaModifier.FINAL)
                    .because("Spring proxies it with a subclass, and the context does not start otherwise");

    @ArchTest
    static final ArchRule aClassWithTransactionalMethodsCanBeProxied =
            classes().that(HAS_TRANSACTIONAL_METHODS)
                    .should().notHaveModifier(JavaModifier.FINAL)
                    .because("Spring proxies it with a subclass, and the context does not start otherwise");

    @ArchTest
    static final ArchRule aTransactionalMethodCanBeIntercepted =
            methods().that().areAnnotatedWith(Transactional.class)
                    .should().notHaveModifier(JavaModifier.FINAL)
                    .because("a final method is not intercepted, so its transaction would silently not exist");
}
