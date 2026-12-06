package ar.edu.utn.frc.tup.p4.reporting.services.challengeformat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
class ChallengeFieldTest {

    @Test
    @DisplayName("A live event reads exactly one name per field, the v8 one")
    void paths_liveEvent_returnsOnlyTheV8Pointer() {
        // THEN
        assertEquals(List.of("/id_user"), ChallengeField.STUDENT.paths(false));
        assertEquals(List.of("/id_course"), ChallengeField.COURSE.paths(false));
        assertEquals(List.of("/challenge_id"), ChallengeField.CHALLENGE.paths(false));
        assertEquals(List.of("/challenge_type"), ChallengeField.CHALLENGE_TYPE.paths(false));
        assertEquals(List.of("/result/status"), ChallengeField.STATUS.paths(false));
        assertEquals(List.of("/result/completed_at"), ChallengeField.COMPLETED_AT.paths(false));
        assertEquals(List.of("/result/attempt_number"), ChallengeField.ATTEMPT_NUMBER.paths(false));
        assertEquals(List.of("/result/max_attempts"), ChallengeField.MAX_ATTEMPTS.paths(false));
        assertEquals(List.of("/result/last_attempt"), ChallengeField.LAST_ATTEMPT.paths(false));
        assertEquals(List.of("/result/resolution_time"), ChallengeField.RESOLUTION_TIME.paths(false));
        assertEquals(List.of("/resources/xp"), ChallengeField.XP.paths(false));
    }

    @Test
    @DisplayName("A legacy event reads the v8 name first and the old names after it")
    void paths_legacyEvent_putsV8First() {
        // WHEN
        List<String> student = ChallengeField.STUDENT.paths(true);

        // THEN
        assertEquals("/id_user", student.get(0));
        assertTrue(student.containsAll(List.of("/student_id", "/userId", "/studentId")));
    }

    @Test
    @DisplayName("The legacy names never reach the live list")
    void paths_liveEvent_neverContainsLegacyNames() {
        // THEN
        for (ChallengeField field : ChallengeField.values()) {
            assertEquals(1, field.paths(false).size(), field.name());
        }
    }
}
