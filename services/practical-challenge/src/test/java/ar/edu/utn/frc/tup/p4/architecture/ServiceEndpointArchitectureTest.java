package ar.edu.utn.frc.tup.p4.architecture;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.authz.ServiceEndpointArchitecture;
import ar.edu.utn.frc.tup.p4.controllers.AttemptQueryController;
import ar.edu.utn.frc.tup.p4.controllers.LocalAttemptCreationController;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.publication.web.FreezePublicationRequest;
import ar.edu.utn.frc.tup.p4.publication.web.PublicationController;
import ar.edu.utn.frc.tup.p4.workspace.web.GitHubInstallationTokenController;
import ar.edu.utn.frc.tup.p4.workspace.web.GitHubInstallationVerificationController;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationTokenRequest;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/** Checks that every service-reachable MVC endpoint declares an explicit service scope. */
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "authz.users-base-url=http://users.test"})
class ServiceEndpointArchitectureTest {

    private static final Map<String, String> SERVICE_ENDPOINT_EXCEPTIONS = Map.ofEntries(
            Map.entry("gateway internal diagnostics",
                    "GET /api/practical-challenge/internal"),
            Map.entry("GitHub installation verification is service-only; authz-starter 0.2.0 requires a person permission "
                    + "value for @RequirePermission",
                    "GET /api/practical-challenge/internal/github/app-installations/{installation_id}"),
            Map.entry("Sandbox installation-token mint is service-only with its own practical-challenge.workspace.read-token "
                    + "scope; authz-starter 0.2.0 requires a person permission value for @RequirePermission",
                    "POST /api/practical-challenge/workspace/github/installation-tokens"),
            Map.entry("Motor opens attempts with the deployed MS role; its registry grant is practical-challenge.ping.read "
                    + "and no dedicated person permission may be used as a service scope",
                    "POST /api/practical-challenge/attempts"),
            Map.entry("Motor reads finalization with the deployed MS role and only holds practical-challenge.ping.read",
                    "GET /api/practical-challenge/attempts/{id}/finalized"),
            Map.entry("Motor polls provisioning with the deployed MS role and only holds practical-challenge.ping.read",
                    "GET /api/practical-challenge/attempts/{id}/provisioning-status"),
            Map.entry("Motor freezes with the MS role plus the publication.freeze authority; the registry has no person "
                    + "permission for this service-only handler",
                    "POST /api/practical-challenge/publications/freeze"),
            Map.entry("The stack layer build worker is a service with the deployed MS role and no person behind it, so no "
                    + "person permission exists for claiming a layer build",
                    "POST /api/practical-challenge/stack-layer-builds/claim"),
            Map.entry("The stack layer build worker is a service with the deployed MS role and no person behind it, so no "
                    + "person permission exists for publishing a built layer",
                    "POST /api/practical-challenge/stack-layer-builds/{challengeId}/complete"),
            Map.entry("The stack layer build worker is a service with the deployed MS role and no person behind it, so no "
                    + "person permission exists for recording a failed layer build",
                    "POST /api/practical-challenge/stack-layer-builds/{challengeId}/fail"),
            Map.entry("The stack layer build worker is a service with the deployed MS role and no person behind it, so no "
                    + "person permission exists for reading a layer build state",
                    "GET /api/practical-challenge/stack-layer-builds/{challengeId}"),
            Map.entry("The stack layer build worker uploads the blob of its claimed build, guarded by X-Claim-Token; "
                    + "there is no person behind it",
                    "PUT /api/practical-challenge/stack-layer-builds/{challengeId}/blobs/{sha256}"),
            Map.entry("The stack layer build worker uploads the manifest of its claimed build, guarded by X-Claim-Token; "
                    + "there is no person behind it",
                    "PUT /api/practical-challenge/stack-layer-builds/{challengeId}/manifests/{alias}/{arch}"));

    @Autowired
    private ApplicationContext context;

    @Test
    void serviceReachableRoutesDeclareAServiceScope() {
        assertDoesNotThrow(() -> ServiceEndpointArchitecture.assertServiceScopesDeclared(context,
                SERVICE_ENDPOINT_EXCEPTIONS));
    }

    @Test
    void serviceOnlyGitHubRoutesKeepTheirScopeGuardsWithoutInventingPersonPermissions() throws Exception {
        var verification = GitHubInstallationVerificationController.class
                .getDeclaredMethod("verifyInstallation", String.class);
        var tokenMint = GitHubInstallationTokenController.class
                .getDeclaredMethod("installationToken", GitHubInstallationTokenRequest.class);

        Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(verification, RequirePermission.class))
                .isNull();
        Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(tokenMint, RequirePermission.class))
                .isNull();
        Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(verification, PreAuthorize.class).value())
                .isEqualTo("hasRole('MS') and hasAuthority('practical-challenge.github.installation.verify')");
        Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(tokenMint, PreAuthorize.class).value())
                .isEqualTo("hasRole('MS') and hasAuthority('practical-challenge.workspace.read-token')");
    }

    @Test
    void serviceOnlyAttemptAndPublicationHandlersKeepTheirRealM2mGates() throws Exception {
        var attemptStart = LocalAttemptCreationController.class
                .getDeclaredMethod("start", AttemptCreateRequest.class, String.class);
        var finalized = AttemptQueryController.class.getDeclaredMethod("finalized", String.class);
        var provisioning = AttemptQueryController.class.getDeclaredMethod("provisioningStatus", String.class);
        var freeze = PublicationController.class.getDeclaredMethod("freeze", FreezePublicationRequest.class,
                java.util.UUID.class, String.class);

        for (var handler : java.util.List.of(attemptStart, finalized, provisioning)) {
            Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(handler, RequirePermission.class))
                    .as(handler.getName()).isNull();
            Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(handler, PreAuthorize.class).value())
                    .as(handler.getName()).isEqualTo("hasRole('MS')");
        }
        Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(freeze, RequirePermission.class)).isNull();
        Assertions.assertThat(AnnotatedElementUtils.findMergedAnnotation(freeze, PreAuthorize.class).value())
                .isEqualTo("hasRole('MS') and hasAuthority('practical-challenge.publication.freeze')");
    }
}
