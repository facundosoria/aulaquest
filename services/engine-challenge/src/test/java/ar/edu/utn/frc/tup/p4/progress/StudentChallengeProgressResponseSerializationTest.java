package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentChallengeProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Verifies the distinct best and counted scores on the HTTP wire. */
class StudentChallengeProgressResponseSerializationTest {
    @Test
    void serializesAndReadsBothScoresInSnakeCase() throws Exception {
        UUID challengeId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        StudentChallengeProgressResponse response = new StudentChallengeProgressResponse(
                challengeId, "Retry challenge", ChallengeProgressStatus.COMPLETED, 2, 1,
                new BigDecimal("85.00"), new BigDecimal("40.00"));
        ObjectMapper mapper = new ObjectMapper();

        String json = mapper.writeValueAsString(response);
        JsonNode tree = mapper.readTree(json);

        assertThat(tree.get("best_score").decimalValue()).isEqualByComparingTo("85.00");
        assertThat(tree.get("counted_score").decimalValue()).isEqualByComparingTo("40.00");
        assertThat(tree.has("bestScore")).isFalse();
        assertThat(tree.has("countedScore")).isFalse();
        assertThat(tree.get("challenge_id").asText()).isEqualTo(challengeId.toString());

        StudentChallengeProgressResponse decoded = mapper.readValue(json, StudentChallengeProgressResponse.class);
        assertThat(decoded.bestScore()).isEqualByComparingTo("85.00");
        assertThat(decoded.countedScore()).isEqualByComparingTo("40.00");
    }
}
