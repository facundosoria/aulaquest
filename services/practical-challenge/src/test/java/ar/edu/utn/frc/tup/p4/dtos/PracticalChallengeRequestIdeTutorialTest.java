package ar.edu.utn.frc.tup.p4.dtos;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** The creation request reads the IDE tutorial mark from its snake_case key; absent means a normal challenge. */
class PracticalChallengeRequestIdeTutorialTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsTheMarkWhenPresent() throws Exception {
        PracticalChallengeRequest request = mapper.readValue(
                "{\"challenge_id\":\"c\",\"ide_tutorial\":true}", PracticalChallengeRequest.class);

        assertThat(request.getIdeTutorial()).isTrue();
    }

    @Test
    void leavesItNullWhenAbsent() throws Exception {
        PracticalChallengeRequest request = mapper.readValue(
                "{\"challenge_id\":\"c\"}", PracticalChallengeRequest.class);

        assertThat(request.getIdeTutorial()).isNull();
    }
}
