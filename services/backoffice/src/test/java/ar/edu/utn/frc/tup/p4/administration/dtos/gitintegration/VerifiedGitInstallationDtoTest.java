package ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wire contract of the verified installation DTO: Lombok accessors and the
 * explicit snake_case names of the cross-service response.
 */
@Tag("unit")
@DisplayName("VerifiedGitInstallationDto")
class VerifiedGitInstallationDtoTest {

    @Test
    @DisplayName("all-args constructor fills the three fields and getters return them")
    void constructorAndGetters_anyValues_returnTheSameValues() {
        // GIVEN / WHEN
        VerifiedGitInstallationDto dto = new VerifiedGitInstallationDto(123456789L, "canonical-org", "Organization");

        // THEN
        assertThat(dto.getInstallationId()).isEqualTo(123456789L);
        assertThat(dto.getOrganization()).isEqualTo("canonical-org");
        assertThat(dto.getTargetType()).isEqualTo("Organization");
    }

    @Test
    @DisplayName("Jackson writes only the snake_case wire names")
    void serialize_anyDto_writesSnakeCaseNames() {
        // GIVEN
        JsonMapper mapper = JsonMapper.builder().build();
        VerifiedGitInstallationDto dto = new VerifiedGitInstallationDto(123456789L, "canonical-org", "Organization");

        // WHEN
        String json = mapper.writeValueAsString(dto);

        // THEN
        assertThat(json)
                .contains("\"installation_id\":123456789")
                .contains("\"organization\":\"canonical-org\"")
                .contains("\"target_type\":\"Organization\"")
                .doesNotContain("installationId", "targetType");
    }

    @Test
    @DisplayName("Jackson reads the snake_case wire names into the getters")
    void deserialize_snakeCaseBody_fillsTheFields() {
        // GIVEN
        JsonMapper mapper = JsonMapper.builder().build();
        String json = "{\"installation_id\":123456789,\"organization\":\"canonical-org\","
                + "\"target_type\":\"Organization\"}";

        // WHEN
        VerifiedGitInstallationDto dto = mapper.readValue(json, VerifiedGitInstallationDto.class);

        // THEN
        assertThat(dto.getInstallationId()).isEqualTo(123456789L);
        assertThat(dto.getOrganization()).isEqualTo("canonical-org");
        assertThat(dto.getTargetType()).isEqualTo("Organization");
    }
}
