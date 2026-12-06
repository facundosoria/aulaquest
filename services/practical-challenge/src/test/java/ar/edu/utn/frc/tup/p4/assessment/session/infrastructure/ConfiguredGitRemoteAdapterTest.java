package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ConfiguredGitRemoteAdapterTest {

    private static final UUID SESSION_ID = UUID.fromString("4d9130a5-b719-4fc9-94a8-90fe679c149a");

    @Test
    void buildsTheProxyRemoteFromGatewayAndPrivatePrefix() {
        ConfiguredGitRemoteAdapter adapter = new ConfiguredGitRemoteAdapter(
                "https://gateway.example.test/root/", "/api/practical-challenge/");
        AssessmentSessionEntity session = AssessmentSessionEntity.builder().id(SESSION_ID).build();

        GitRemote remote = adapter.remoteFor(session);

        assertThat(remote.url()).isEqualTo("https://gateway.example.test/root/api/practical-challenge"
                + "/assessment/git/4d9130a5-b719-4fc9-94a8-90fe679c149a/repo.git");
        assertThat(remote.branch()).isEqualTo("main");
    }

    @Test
    void usesDesktopGitRemoteOverrideWithThePrivatePrefix() {
        ConfiguredGitRemoteAdapter adapter = new ConfiguredGitRemoteAdapter(
                "http://api-gateway:8080", "https://public.example.test/base/", "/api/practical-challenge/");
        AssessmentSessionEntity session = AssessmentSessionEntity.builder().id(SESSION_ID).build();

        GitRemote remote = adapter.remoteFor(session);

        assertThat(remote.url()).isEqualTo("https://public.example.test/base/api/practical-challenge"
                + "/assessment/git/4d9130a5-b719-4fc9-94a8-90fe679c149a/repo.git");
    }

    @Test
    void blankDesktopGitRemoteOverrideFallsBackToGateway() {
        ConfiguredGitRemoteAdapter adapter = new ConfiguredGitRemoteAdapter(
                "https://gateway.example.test/root/", " ", "/api/practical-challenge/");
        AssessmentSessionEntity session = AssessmentSessionEntity.builder().id(SESSION_ID).build();

        assertThat(adapter.remoteFor(session).url()).startsWith("https://gateway.example.test/root/api/practical-challenge/");
    }

    @Test
    void rejectsInvalidDesktopGitRemoteOverride() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ConfiguredGitRemoteAdapter(
                "https://gateway.example.test", "ftp://public.example.test", "/api/practical-challenge"))
                .withMessageContaining("app.assessment.desktop.git-remote-base-url");
    }

    @Test
    void rejectsGatewayUrisThatCannotBePublicHttpRemotes() {
        for (String invalid : new String[] {"", "not a URI", "ftp://gateway.example.test", "https://u:p@gateway.test",
                "https:///missing-host", "https://gateway.test?query=1", "https://gateway.test#fragment",
                "https://gateway.test/a/../b", "https://gateway.test/a/%2e%2e/b", "https://gateway.test/a b",
                "https://gateway.example.test:70000", "https://gateway.test/path?query=1",
                "https://gateway.test/path#fragment"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new ConfiguredGitRemoteAdapter(invalid,
                    "/api/practical-challenge"));
        }
    }

    @Test
    void rejectsInvalidPublicPaths() {
        for (String invalid : new String[] {"", "api/public", "/api/public?x=1", "/api/public#x", "/api//public",
                "/api/../public", "/api/%2e%2e/public", "/api\\public", "/api/public with-space"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new ConfiguredGitRemoteAdapter(
                    "https://gateway.example.test", invalid));
        }
    }

    @Test
    void reportsMissingConfigurationWithoutEchoingInput() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ConfiguredGitRemoteAdapter(null,
                "/api/practical-challenge"))
                .withMessage("app.gateway-url cannot be blank");
        assertThatIllegalArgumentException().isThrownBy(() -> new ConfiguredGitRemoteAdapter(
                "https://gateway.example.test", " "))
                .withMessage("app.api.private-path cannot be blank");
    }
}
