package ar.edu.utn.frc.tup.p4.workspace.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Locks the integration offer and the operational documentation of the verification endpoint. */
class GitHubInstallationVerificationMetadataTest {

    private static final String OFFER = "practical-challenge.github.installation.verify";

    private static final Path INTEGRATION = Path.of("tpi-integration.yml");

    private static final Path DOC = Path.of("docs/app_doc/github-app-installation-verification.md");

    @Test
    void offersTheVerificationScopeExactlyOnce() throws IOException {
        long offers = Files.readAllLines(INTEGRATION).stream()
                .filter(line -> line.trim().equals("- " + OFFER))
                .count();

        assertThat(offers).isEqualTo(1);
    }

    @Test
    void documentsRouteCodesAndExternalPrerequisites() throws IOException {
        String doc = Files.readString(DOC);

        assertThat(doc).contains("GET /api/practical-challenge/internal/github/app-installations/{installation_id}");
        assertThat(doc).contains("practical-challenge.github.installation.verify");
        assertThat(doc).contains("X-Organization-Id");
        assertThat(doc).contains("Course and Backoffice");
        for (String code : List.of("installation_id_invalid", "installation_not_found_for_app",
                "installation_target_not_organization", "github_installation_response_invalid",
                "github_app_authentication_failed", "github_unavailable", "github_rate_limited")) {
            assertThat(doc).contains(code);
        }
        for (String prose : List.of("Gateway allowlist", "service-client provisioning", "Courses",
                "end-to-end", "does not mint", "does not persist")) {
            assertThat(doc).containsIgnoringCase(prose);
        }
    }
}
