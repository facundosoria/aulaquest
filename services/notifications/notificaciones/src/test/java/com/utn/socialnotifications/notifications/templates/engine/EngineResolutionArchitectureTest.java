package com.utn.socialnotifications.notifications.templates.engine;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * G02-T12 structural test for G02-T04 BR-01: template resolution is a key lookup through the
 * resolver port, never a branch per event type nor a direct repository read.
 */
@AnalyzeClasses(packages = "com.utn.socialnotifications.notifications.templates")
class EngineResolutionArchitectureTest {

    /** The engine must not read templates straight from the repository (nor bypass the cache). */
    @ArchTest
    static final ArchRule engineMustNotDependOnTheRepository =
            noClasses().that().resideInAPackage("..templates.engine..")
                    .should().dependOnClassesThat().resideInAPackage("..templates.repository..");

    /** The engine resolves templates only through the resolver port (G02-T10). */
    @ArchTest
    static final ArchRule engineResolvesThroughTheResolverPort =
            classes().that().haveSimpleName("NotificationTemplateEngine")
                    .should().dependOnClassesThat().haveSimpleName("ApprovedTemplateResolver");
}
