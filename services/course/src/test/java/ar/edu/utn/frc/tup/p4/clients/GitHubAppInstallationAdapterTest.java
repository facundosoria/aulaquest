package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationAdapter.Callback;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationAdapter.SetupAction;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationException.Reason;
import ar.edu.utn.frc.tup.p4.configs.GitHubAppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitHubAppInstallationAdapterTest {

    private static final String STATE = "single-use-state";

    private GitHubAppProperties properties;
    private GitHubAppInstallationAdapter adapter;

    @BeforeEach
    void setUp() {
        properties = new GitHubAppProperties();
        properties.setSlug("tpi-course-app");
        adapter = new GitHubAppInstallationAdapter(properties);
    }

    @Test
    void buildsThePublicInstallationUrlWithTheState() {
        String url = adapter.buildInstallationUrl(STATE);

        assertThat(url).isEqualTo(
                "https://github.com/apps/tpi-course-app/installations/new?state=single-use-state");
    }

    @Test
    void encodesTheStateSoItCannotAddQueryParameters() {
        String url = adapter.buildInstallationUrl("a b&state=attacker");

        assertThat(url).isEqualTo(
                "https://github.com/apps/tpi-course-app/installations/new?state=a%20b%26state%3Dattacker");
    }

    @Test
    void usesTheConfiguredInstallBaseForGitHubEnterprise() {
        properties.setInstallBaseUrl("https://github.enterprise.test/");

        String url = adapter.buildInstallationUrl(STATE);

        assertThat(url).isEqualTo(
                "https://github.enterprise.test/apps/tpi-course-app/installations/new?state=single-use-state");
    }

    @Test
    void rejectsStartWhenTheAppSlugIsNotConfigured() {
        properties.setSlug(" ");

        assertThatThrownBy(() -> adapter.buildInstallationUrl(STATE))
                .isInstanceOfSatisfying(GitHubAppInstallationException.class, exception -> {
                    assertThat(exception.getReason()).isEqualTo(Reason.NOT_CONFIGURED);
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void rejectsStartWithoutAState() {
        assertThatThrownBy(() -> adapter.buildInstallationUrl(" "))
                .isInstanceOfSatisfying(GitHubAppInstallationException.class, exception -> {
                    assertThat(exception.getReason()).isEqualTo(Reason.INVALID_STATE);
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    void parsesAValidInstallationId() {
        Optional<Callback> callback = adapter.parseCallback("12345678", "install");

        assertThat(callback).isPresent();
        assertThat(callback.get().installationId()).isEqualTo(12345678L);
        assertThat(callback.get().setupAction()).isEqualTo(SetupAction.INSTALL);
    }

    @Test
    void parsesTheUpdateSetupAction() {
        Optional<Callback> callback = adapter.parseCallback("42", "update");

        assertThat(callback).isPresent();
        assertThat(callback.get().setupAction()).isEqualTo(SetupAction.UPDATE);
    }

    @Test
    void unknownSetupActionsAreInformationalOnly() {
        assertThat(adapter.parseCallback("42", "request").orElseThrow().setupAction())
                .isEqualTo(SetupAction.UNKNOWN);
        assertThat(adapter.parseCallback("42", null).orElseThrow().setupAction())
                .isEqualTo(SetupAction.UNKNOWN);
    }

    @Test
    void missingInstallationIdMeansTheInstallationWasCancelled() {
        assertThat(adapter.parseCallback(null, "install")).isEmpty();
        assertThat(adapter.parseCallback("  ", "install")).isEmpty();
    }

    @Test
    void rejectsNonNumericInstallationIds() {
        assertThatInvalidInstallationId("abc");
        assertThatInvalidInstallationId("12-34");
        assertThatInvalidInstallationId("1.5");
    }

    @Test
    void rejectsZeroAndNegativeInstallationIds() {
        assertThatInvalidInstallationId("0");
        assertThatInvalidInstallationId("-1");
    }

    @Test
    void acceptsLargePositiveInstallationIdsInsideTheSignedLongRange() {
        Optional<Callback> callback = adapter.parseCallback("1234567890123456789", "install");

        assertThat(callback).isPresent();
        assertThat(callback.get().installationId()).isEqualTo(1234567890123456789L);
    }

    @Test
    void acceptsTheLargestPositiveSignedLongInstallationId() {
        Optional<Callback> callback = adapter.parseCallback("9223372036854775807", "install");

        assertThat(callback).isPresent();
        assertThat(callback.get().installationId()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void rejectsInstallationIdsAboveTheSignedLongRange() {
        assertThatInvalidInstallationId("9223372036854775808");
        assertThatInvalidInstallationId("12345678901234567890");
    }

    private void assertThatInvalidInstallationId(String installationId) {
        assertThatThrownBy(() -> adapter.parseCallback(installationId, "install"))
                .isInstanceOfSatisfying(GitHubAppInstallationException.class, exception -> {
                    assertThat(exception.getReason()).isEqualTo(Reason.INVALID_INSTALLATION_ID);
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }
}
