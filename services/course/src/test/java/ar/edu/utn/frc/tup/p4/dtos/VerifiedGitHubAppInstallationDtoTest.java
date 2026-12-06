package ar.edu.utn.frc.tup.p4.dtos;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The verified installation DTO uses the agreed snake_case wire names exactly,
 * so the course service and Practical Challenges cannot drift silently.
 */
class VerifiedGitHubAppInstallationDtoTest {

    private static final long INSTALLATION_ID = 123456789L;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void readsTheAgreedSnakeCaseContract() throws Exception {
        VerifiedGitHubAppInstallationDto verified = json.readValue(
                "{\"installation_id\":" + INSTALLATION_ID
                        + ",\"organization\":\"canonical-org\",\"target_type\":\"Organization\"}",
                VerifiedGitHubAppInstallationDto.class);

        assertEquals(INSTALLATION_ID, verified.installationId());
        assertEquals("canonical-org", verified.organization());
        assertEquals("Organization", verified.targetType());
    }

    @Test
    void writesTheAgreedSnakeCaseContract() throws Exception {
        VerifiedGitHubAppInstallationDto verified =
                new VerifiedGitHubAppInstallationDto(INSTALLATION_ID, "canonical-org", "Organization");

        JsonNode tree = json.readTree(json.writeValueAsString(verified));

        assertThat(tree.get("installation_id").asLong()).isEqualTo(INSTALLATION_ID);
        assertThat(tree.get("organization").asText()).isEqualTo("canonical-org");
        assertThat(tree.get("target_type").asText()).isEqualTo("Organization");
        assertThat(tree.has("installationId")).isFalse();
        assertThat(tree.has("targetType")).isFalse();
    }

    @Test
    void keepsNullsWithoutInventingValues() throws Exception {
        VerifiedGitHubAppInstallationDto verified = json.readValue("{}", VerifiedGitHubAppInstallationDto.class);

        assertThat(verified.installationId()).isNull();
        assertThat(verified.organization()).isNull();
        assertThat(verified.targetType()).isNull();
    }
}
