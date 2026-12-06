package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Pins the additive wire fields of the cohort copy contract (F-04, F-07). */
class ChallengeCopyWireTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void challengeResponseSerializesCohortAndNullableContentFlagsInSnakeCase() {
        ChallengeResponse response = new ChallengeResponse(UUID.randomUUID(), UUID.randomUUID(), "THEORETICAL",
                "PUBLISHED", false, 1, "Title", null, "BASIC", null, 2, 60, null, "content", null, null,
                null, true, "11111111-1111-4111-8111-111111111111", Boolean.TRUE, Boolean.FALSE);

        JsonNode tree = json.valueToTree(response);

        assertThat(tree.get("course_cohort_id").asText()).isEqualTo("11111111-1111-4111-8111-111111111111");
        assertThat(tree.get("can_read_content").asBoolean()).isTrue();
        assertThat(tree.get("can_edit_content").asBoolean()).isFalse();
        assertThat(tree.has("canReadContent")).isFalse();
        assertThat(tree.has("courseCohortId")).isFalse();
    }

    @Test
    void serviceResponsesKeepTheContentFlagsNull() {
        ChallengeResponse response = new ChallengeResponse(UUID.randomUUID(), UUID.randomUUID(), "THEORETICAL",
                "PUBLISHED", false, 1, "Title", null, "BASIC", null, 2, 60, null, "content", null, null,
                null, true, null, null, null);

        JsonNode tree = json.valueToTree(response);

        assertThat(tree.has("course_cohort_id")).isTrue();
        assertThat(tree.get("course_cohort_id").isNull()).isTrue();
        assertThat(tree.get("can_read_content").isNull()).isTrue();
        assertThat(tree.get("can_edit_content").isNull()).isTrue();
    }

    @Test
    void copyOperationResponseCarriesDestinationCohortAndKeepsTheMarketplaceAliases() {
        UUID operation = UUID.randomUUID();
        UUID destination = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        CopyOperationResponse response = new CopyOperationResponse(operation, destination, destination,
                "COMPLETED", source, 3, null, null, cohort);

        JsonNode tree = json.valueToTree(response);

        assertThat(tree.get("operation_id").asText()).isEqualTo(operation.toString());
        assertThat(tree.get("destination_id").asText()).isEqualTo(destination.toString());
        assertThat(tree.get("challenge_id").asText()).isEqualTo(destination.toString());
        assertThat(tree.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(tree.get("source_challenge_id").asText()).isEqualTo(source.toString());
        assertThat(tree.get("source_version").asInt()).isEqualTo(3);
        assertThat(tree.get("destination_course_cohort_id").asText()).isEqualTo(cohort.toString());
        assertThat(tree.has("destinationCourseCohortId")).isFalse();
    }
}
