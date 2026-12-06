package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the status and the reason the authoritative resolver answers for every backend, frontend and persistence
 * combination the creation screen can click, over the same full deployment as {@link TechnologySelectionResolverTest}.
 * The H2 rows answer {@code technology_unavailable} for Java only because that deployment configures no verified
 * Java + H2 base template.
 */
class TechnologySelectionResolverCombinationMatrixTest {

    private final TechnologySelectionResolver resolver = TechnologySelectionResolverTest
            .resolverOver(TechnologySelectionResolverTest.fullDeployment(), true);

    /** Backend, frontend ("none" for no frontend), persistence ("none" or "h2"), then the pinned answer. */
    @ParameterizedTest(name = "{0} + {1} + {2} -> {3} {4} {5} {6}")
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "java|none|none|RESOLVED|-|JAVA|NONE",
        "java|none|h2|UNSUPPORTED|technology_unavailable|-|-",
        "java|angular|none|RESOLVED|-|JAVA|ANGULAR",
        "java|angular|h2|UNSUPPORTED|technology_unavailable|-|-",
        "java|typescript|none|RESOLVED|-|JAVA|TYPESCRIPT",
        "java|typescript|h2|UNSUPPORTED|technology_unavailable|-|-",
        "java|javascript|none|RESOLVED|-|JAVA|JAVASCRIPT",
        "java|javascript|h2|UNSUPPORTED|technology_unavailable|-|-",
        "csharp|none|none|UNSUPPORTED|combination_unavailable|-|-",
        "csharp|none|h2|UNSUPPORTED|h2_requires_java|-|-",
        "csharp|angular|none|RESOLVED|-|CSHARP|ANGULAR",
        "csharp|angular|h2|UNSUPPORTED|h2_requires_java|-|-",
        "csharp|typescript|none|RESOLVED|-|CSHARP|TYPESCRIPT",
        "csharp|typescript|h2|UNSUPPORTED|h2_requires_java|-|-",
        "csharp|javascript|none|RESOLVED|-|CSHARP|JAVASCRIPT",
        "csharp|javascript|h2|UNSUPPORTED|h2_requires_java|-|-",
        "javascript|none|none|NEEDS_CLARIFICATION|-|-|-",
        "javascript|none|h2|UNSUPPORTED|h2_requires_java|-|-",
        "javascript|angular|none|UNSUPPORTED|js_backend_with_frontend_not_supported|-|-",
        "javascript|angular|h2|UNSUPPORTED|h2_requires_java|-|-",
        "javascript|typescript|none|UNSUPPORTED|js_backend_with_frontend_not_supported|-|-",
        "javascript|typescript|h2|UNSUPPORTED|h2_requires_java|-|-",
        "javascript|javascript|none|NEEDS_CLARIFICATION|-|-|-",
        "javascript|javascript|h2|UNSUPPORTED|h2_requires_java|-|-",
        "typescript|none|none|RESOLVED|-|TYPESCRIPT|NONE",
        "typescript|none|h2|UNSUPPORTED|h2_requires_java|-|-",
        "typescript|angular|none|UNSUPPORTED|single_frontend_only|-|-",
        "typescript|angular|h2|UNSUPPORTED|h2_requires_java|-|-",
        "typescript|typescript|none|RESOLVED|-|TYPESCRIPT|NONE",
        "typescript|typescript|h2|UNSUPPORTED|h2_requires_java|-|-",
        "typescript|javascript|none|UNSUPPORTED|js_backend_with_frontend_not_supported|-|-",
        "typescript|javascript|h2|UNSUPPORTED|h2_requires_java|-|-"})
    void theCombinationAnswersWithItsPinnedStatusAndReason(String backend, String frontend, String persistence,
            String status, String reason, String language, String frontendKind) {
        Set<String> selection = new LinkedHashSet<>(List.of(backend));
        if (!"none".equals(frontend)) {
            selection.add(frontend);
        }
        if ("h2".equals(persistence)) {
            selection.add("h2");
        }

        TechnologySelectionResponse answer = resolver.resolve(
                new TechnologySelectionRequest(new ArrayList<>(selection), null, null, null));

        assertThat(answer.status()).isEqualTo(status);
        assertThat(answer.unsupportedReason()).isEqualTo(reason);
        assertThat(answer.language() == null ? null : answer.language().name()).isEqualTo(language);
        assertThat(answer.frontendKind() == null ? null : answer.frontendKind().name()).isEqualTo(frontendKind);
    }

    /**
     * The same clicks over a deployment that pins a verified Java + H2 base template, so H2 is available and the
     * answer reaches the persistence rule creation applies: without a stack H2 is built on the console template only,
     * and a stack carries its own persistence, which must be the one selected.
     */
    @ParameterizedTest(name = "{0} + {1} + {2} with stack {3} -> {4} {5}")
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "java|none|h2|-|RESOLVED|-",
        "java|angular|h2|-|UNSUPPORTED|persistence_unavailable",
        "java|typescript|h2|-|UNSUPPORTED|persistence_unavailable",
        "java|javascript|h2|-|UNSUPPORTED|persistence_unavailable",
        "java|angular|none|-|RESOLVED|-",
        "csharp|none|h2|-|UNSUPPORTED|h2_requires_java",
        "csharp|angular|h2|-|UNSUPPORTED|h2_requires_java",
        "java|none|h2|spring-boot|UNSUPPORTED|stack_mismatch",
        "java|angular|h2|spring-boot|UNSUPPORTED|stack_mismatch",
        "java|none|h2|spring-boot-jpa-h2|RESOLVED|-",
        "java|angular|h2|spring-boot-jpa-h2|RESOLVED|-",
        "java|typescript|h2|spring-boot-jpa-h2|RESOLVED|-",
        "java|none|none|spring-boot|RESOLVED|-",
        "java|none|none|aspnet-core|UNSUPPORTED|stack_mismatch",
        "csharp|angular|none|aspnet-core|RESOLVED|-",
        "csharp|none|none|spring-boot-jpa-h2|UNSUPPORTED|stack_mismatch",
        "csharp|none|h2|aspnet-core-efcore-sqlite|UNSUPPORTED|h2_requires_java",
        "typescript|none|none|spring-boot|UNSUPPORTED|stack_mismatch"})
    void withAnH2PinTheCombinationAnswersWithTheRuleCreationApplies(String backend, String frontend,
            String persistence, String stackId, String status, String reason) {
        TechnologySelectionResolver pinned = TechnologySelectionResolverTest.resolverOver(h2Deployment(), true);
        pinned.setStackBaseTemplates(PracticalChallengeStackTemplateTest.allStacks());

        TechnologySelectionResponse answer = pinned.resolve(
                new TechnologySelectionRequest(selection(backend, frontend, persistence), null, null, null, stackId));

        assertThat(answer.status()).isEqualTo(status);
        assertThat(answer.unsupportedReason()).isEqualTo(reason);
    }

    /**
     * The full deployment of {@link TechnologySelectionResolverTest} plus a verified Java + H2 pin and a C# console
     * template, so every row reaches the persistence and stack rule instead of stopping at an unpinned template.
     * @return the deployment settings
     */
    static MockEnvironment h2Deployment() {
        MockEnvironment environment = TechnologySelectionResolverTest.fullDeployment();
        environment.setProperty("app.toolchain.java.h2.base-template-repository", "org/base-template-java-h2");
        environment.setProperty("app.toolchain.java.h2.base-template-commit-sha", "1".repeat(40));
        environment.setProperty("app.toolchain.csharp.base-template-repository", "org/base-template-csharp");
        return environment;
    }

    /**
     * The clicked technologies as a selection.
     * @param backend the backend id
     * @param frontend the frontend id, "none" for none
     * @param persistence "h2" or "none"
     * @return the selection
     */
    static List<String> selection(String backend, String frontend, String persistence) {
        Set<String> selection = new LinkedHashSet<>(List.of(backend));
        if (!"none".equals(frontend)) {
            selection.add(frontend);
        }
        if ("h2".equals(persistence)) {
            selection.add("h2");
        }
        return new ArrayList<>(selection);
    }
}
