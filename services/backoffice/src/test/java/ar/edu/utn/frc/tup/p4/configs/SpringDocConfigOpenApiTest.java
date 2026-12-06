package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.OpenAPI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests of the OpenAPI "servers" entry built by SpringDocConfig: prod leaves app.url empty, and then the
 * documentation must not point to a fixed (localhost) server.
 */
class SpringDocConfigOpenApiTest {

    private OpenAPI build(String url) {
        SpringDocConfig config = new SpringDocConfig();
        ReflectionTestUtils.setField(config, "url", url);
        ReflectionTestUtils.setField(config, "devName", "tpi-backoffice");
        ReflectionTestUtils.setField(config, "devEmail", "tpi-backoffice@tup.com");
        return config.openApi("tpi-backoffice", "Backoffice", "2.0.0");
    }

    @Test
    @DisplayName("With app.url set, the OpenAPI document lists that server")
    void openApi_withUrl_listsTheServer() {
        OpenAPI openApi = build("https://example.org/api/backoffice");

        assertThat(openApi.getServers()).hasSize(1);
        assertThat(openApi.getServers().get(0).getUrl()).isEqualTo("https://example.org/api/backoffice");
    }

    @Test
    @DisplayName("With app.url empty (prod default), there is no server entry")
    void openApi_withBlankUrl_hasNoServer() {
        assertThat(build("").getServers()).isNullOrEmpty();
        assertThat(build("   ").getServers()).isNullOrEmpty();
    }
}
