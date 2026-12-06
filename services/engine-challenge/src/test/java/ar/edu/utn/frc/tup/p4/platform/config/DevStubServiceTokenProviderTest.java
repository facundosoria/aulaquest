package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * Demo scaffolding behavior (FOLLOW-UP: delete with
 * {@code DevStubServiceTokenProvider} once real service tokens exist).
 */
class DevStubServiceTokenProviderTest {

    private final DevStubServiceTokenProvider provider =
            new DevStubServiceTokenProvider(RestClient.create());

    @Test
    void returnsTheFixedDemoTokenForAnyAudience() {
        assertThat(provider.tokenFor("roadmap", "apertura")).isEqualTo("dev-stub-token");
    }
}
