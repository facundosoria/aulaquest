package ar.edu.utn.frc.tup.p4.publication.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * The permission catalogue validator must accept the service-only freeze handler once it no
 * longer declares a person permission, while still rejecting unknown person permission codes.
 */
class PublicationPermissionCatalogStartupTest {

    private static final String[] REAL_CODES = {
            "practical-challenge.assessment-evidence.erase",
            "practical-challenge.assessment-evidence.read",
            "practical-challenge.attempt-evaluation.write",
            "practical-challenge.attempt.read",
            "practical-challenge.attempt.write",
            "practical-challenge.authoring-copilot.write",
            "practical-challenge.bugfix-baseline.read",
            "practical-challenge.bugfix-baseline.write",
            "practical-challenge.challenge-authoring.read",
            "practical-challenge.challenge.read",
            "practical-challenge.challenge.write",
            "practical-challenge.correction.read",
            "practical-challenge.correction.requeue",
            "practical-challenge.course-attempt-summary.read",
            "practical-challenge.git-authorization.read",
            "practical-challenge.git-authorization.write",
            "practical-challenge.grade-adjustment.read",
            "practical-challenge.grade-adjustment.write",
            "practical-challenge.my-attempt.read",
            "practical-challenge.my-workspace.read",
            "practical-challenge.refactoring-baseline.read",
            "practical-challenge.refactoring-baseline.write",
            "practical-challenge.reference-solution.read",
            "practical-challenge.reference-solution.write",
            "practical-challenge.regrade.read",
            "practical-challenge.regrade.write",
            "practical-challenge.review-mark.write",
            "practical-challenge.rubric.read",
            "practical-challenge.rubric.write",
            "practical-challenge.sokoban-authoring.read",
            "practical-challenge.sokoban-level.write",
            "practical-challenge.sokoban.read",
            "practical-challenge.tutor.read",
            "practical-challenge.tutor.write",
            "practical-challenge.workspace.read",
            "practical-challenge.workspace-status.read",
            "practical-challenge.workspace.write"};

    private static final String REAL_CATALOGUE = java.util.Arrays.stream(REAL_CODES)
            .map(code -> "\"code\": \"" + code + "\"")
            .collect(java.util.stream.Collectors.joining("\n"));

    @Test
    void theServiceOnlyFreezeStartsAgainstTheCatalogueThatLacksItsFormerPermission() throws Exception {
        Path catalogue = catalogue(REAL_CATALOGUE);

        try (var context = context(catalogue, PublicationController.class, PersonProbe.class)) {
            assertThatCode(context::refresh).doesNotThrowAnyException();
            assertThat(AnnotatedElementUtils.findMergedAnnotation(
                    PublicationController.class.getDeclaredMethod("freeze", FreezePublicationRequest.class,
                            UUID.class, String.class), RequirePermission.class)).isNull();
        }
    }

    @Test
    void aFormerPersonPermissionOnAFreezeHandlerWouldStillFailStartup() throws Exception {
        Path catalogue = catalogue(REAL_CATALOGUE);

        try (var context = context(catalogue, FormerFreezeProbe.class)) {
            assertThatThrownBy(context::refresh)
                    .hasMessageContaining("practical-challenge.publication.freeze");
        }
    }

    @Test
    void anUnknownPersonPermissionCodeStillFailsStartup() throws Exception {
        Path catalogue = catalogue(java.util.Arrays.stream(REAL_CODES)
                .filter(code -> !code.equals("practical-challenge.attempt.read"))
                .map(code -> "\"code\": \"" + code + "\"")
                .collect(java.util.stream.Collectors.joining("\n")));

        try (var context = context(catalogue, PersonProbe.class)) {
            assertThatThrownBy(context::refresh)
                    .hasMessageContaining("practical-challenge.attempt.read");
        }
    }

    private static Path catalogue(String codes) throws Exception {
        Path file = Files.createTempFile("permission-catalogue", ".txt");
        Files.writeString(file, codes);
        file.toFile().deleteOnExit();
        return file;
    }

    private static AnnotationConfigWebApplicationContext context(Path catalogue,
            Class<?>... handlers) {
        var context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("catalogue-test", Map.of(
                "authz.catalog-path", catalogue.toString(),
                "authz.mode", "off",
                "authz.users-base-url", "http://users.test")));
        context.register(Dependencies.class, AuthzAutoConfiguration.class);
        context.register(handlers);
        return context;
    }

    @Configuration(proxyBeanMethods = false)
    static class Dependencies {

        @Bean
        PermissionSource permissionSource() {
            return mock(PermissionSource.class);
        }

        @Bean
        PublicationFreezeService publicationFreezeService() {
            return mock(PublicationFreezeService.class);
        }
    }

    /** Representative person handler whose code exists in the deployed catalogue. */
    @RestController
    static class PersonProbe {

        @RequirePermission(value = "practical-challenge.attempt.read", legacyRoles = {"PROFESSOR"})
        @GetMapping("/test/person-probe")
        String read() {
            return "ok";
        }
    }

    /** Reproduces the removed annotation so the test proves the catalogue would reject it. */
    @RestController
    static class FormerFreezeProbe {

        @RequirePermission(value = "practical-challenge.publication.freeze")
        @GetMapping("/test/former-freeze-probe")
        String freeze() {
            return "ok";
        }
    }
}
