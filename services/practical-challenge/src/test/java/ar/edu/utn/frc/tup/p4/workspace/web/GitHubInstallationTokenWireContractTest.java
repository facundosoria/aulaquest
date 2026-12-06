package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationTokenRequest;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationTokenResponse;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the published W3/W4 wire: {@code {repository}} in and
 * {@code {token, expires_at}} out, with every member explicitly snake_case.
 */
class GitHubInstallationTokenWireContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void requestDeclaresRepositoryExplicitly() {
        assertThat(GitHubInstallationTokenRequest.class.isRecord()).isTrue();
        for (var component : GitHubInstallationTokenRequest.class.getRecordComponents()) {
            JsonProperty annotation = component.getAccessor().getAnnotation(JsonProperty.class);
            assertThat(annotation).isNotNull();
            assertThat(annotation.value()).isEqualTo("repository");
        }
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(
                new GitHubInstallationTokenRequest("2026-P4-BE/repo"))).propertyNames())
                .containsExactly("repository");
    }

    @Test
    void responseDeclaresTokenAndExpiresAtInSnakeCase() {
        assertThat(GitHubInstallationTokenResponse.class.isRecord()).isTrue();
        var names = java.util.Arrays.stream(GitHubInstallationTokenResponse.class.getRecordComponents())
                .map(component -> component.getAccessor().getAnnotation(JsonProperty.class))
                .toList();
        assertThat(names).allSatisfy(annotation -> assertThat(annotation).isNotNull());
        assertThat(names).extracting(JsonProperty::value).containsExactly("token", "expires_at");
    }

    @Test
    void responseRoundTripsWithTheExactWireNames() {
        GitHubInstallationTokenResponse response =
                new GitHubInstallationTokenResponse("ghs-token", "2026-10-24T12:00:00Z");

        String json = MAPPER.writeValueAsString(response);

        assertThat(MAPPER.readTree(json).propertyNames()).containsExactly("token", "expires_at");
        assertThat(json).doesNotContain("expiresAt");
        assertThat(MAPPER.readValue(json, GitHubInstallationTokenResponse.class)).isEqualTo(response);
    }
}
