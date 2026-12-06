package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the shipped template pins: a planned web stack of the bundled contract is offered only from an immutable
 * template, so its configuration must name a repository and a full commit. The pins ship next to the contract, so a
 * stack cannot reach the catalog with a template nobody can resolve.
 */
class WebStackTemplatePinTest {

    /**
     * Stacks whose HTTP-service template is not published yet, so there is nothing to pin. Both ASP.NET Core
     * templates are still outside this repository (see docs/app_doc/fullstack-provisioning.md, "Qué falta fuera de
     * este repositorio"). An entry leaves this list the moment its template is published, so the exemption can only
     * shrink: never add a stack here to silence the pin rule.
     */
    private static final Set<String> TEMPLATES_NOT_PUBLISHED = Set.of();

    /** A full lowercase Git commit id, the only pin the resolver accepts. */
    private static final Pattern FULL_SHA = Pattern.compile("[a-f0-9]{40}");

    @Test
    void everyPlannedWebStackWhoseTemplateIsPublishedCarriesACompletePin() throws IOException {
        MockEnvironment environment = shippedEnvironment();
        List<Stack> planned = new WebStackProperties().contract(new DefaultResourceLoader()).stacks().stream()
                .filter(stack -> "HTTP_SERVICE".equals(stack.mode()))
                .filter(stack -> WebStackContract.STATUS_PLANNED.equals(stack.status()))
                .filter(stack -> !TEMPLATES_NOT_PUBLISHED.contains(stack.id()))
                .toList();

        assertThat(planned).as("planned HTTP service stacks of the bundled contract").isNotEmpty();
        assertThat(planned).allSatisfy(stack -> {
            String prefix = "app.fullstack.stacks." + stack.id() + ".";
            assertThat(environment.getProperty(prefix + "template-repository"))
                    .as("%s template-repository", stack.id()).isNotBlank();
            assertThat(environment.getProperty(prefix + "template-commit-sha"))
                    .as("%s template-commit-sha", stack.id()).matches(FULL_SHA);
        });
    }

    /**
     * Reads the shipped file, not a copy: the test classpath shadows {@code application.properties} with its own.
     * @return the environment of the deployed defaults, with no environment variable overriding them
     * @throws IOException when the shipped file cannot be read
     */
    private static MockEnvironment shippedEnvironment() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addLast(new ResourcePropertySource("shippedApplicationProperties",
                new FileSystemResource("src/main/resources/application.properties")));
        return environment;
    }
}
