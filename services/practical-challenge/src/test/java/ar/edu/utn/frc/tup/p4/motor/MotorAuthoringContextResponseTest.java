package ar.edu.utn.frc.tup.p4.motor;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** Motor's authoring context carries the IDE tutorial mark; without it the challenge is a normal one. */
class MotorAuthoringContextResponseTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsTheTutorialMarkFromMotor() throws Exception {
        MotorAuthoringContextResponse context = mapper.readValue(
                "{\"author_id\":\"a\",\"type\":\"PRACTICAL\",\"ide_tutorial\":true}",
                MotorAuthoringContextResponse.class);

        assertThat(context.getIdeTutorial()).isTrue();
    }

    @Test
    void anOlderMotorWithoutTheMarkReadsAsANormalChallenge() throws Exception {
        MotorAuthoringContextResponse context = mapper.readValue(
                "{\"author_id\":\"a\",\"type\":\"PRACTICAL\"}", MotorAuthoringContextResponse.class);

        assertThat(context.getIdeTutorial()).isNull();
    }
}
