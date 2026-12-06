package ar.edu.utn.frc.tup.p4.attempts.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Who opens which attempt: the value the item choice travels with into the insert. */
@DisplayName("AttemptTarget")
class AttemptTargetTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID NODE = UUID.randomUUID();

    @Test
    @DisplayName("keeps the four identities of the opening")
    void keepsTheIdentities() {
        AttemptTarget target = new AttemptTarget(STUDENT, CHALLENGE, COURSE, NODE);

        assertThat(target.studentId()).isEqualTo(STUDENT);
        assertThat(target.challengeId()).isEqualTo(CHALLENGE);
        assertThat(target.courseId()).isEqualTo(COURSE);
        assertThat(target.nodeId()).isEqualTo(NODE);
    }

    @Test
    @DisplayName("two openings of the same student, challenge, course and node are equal")
    void equalOpenings() {
        assertThat(new AttemptTarget(STUDENT, CHALLENGE, COURSE, NODE))
                .isEqualTo(new AttemptTarget(STUDENT, CHALLENGE, COURSE, NODE))
                .hasSameHashCodeAs(new AttemptTarget(STUDENT, CHALLENGE, COURSE, NODE));
    }

    @Test
    @DisplayName("the node is left to the opening to validate, so it reports its own field error")
    void allowsAMissingNode() {
        assertThat(new AttemptTarget(STUDENT, CHALLENGE, COURSE, null).nodeId()).isNull();
    }

    @Test
    @DisplayName("an opening without student is a programming error")
    void requiresTheStudent() {
        assertThatThrownBy(() -> new AttemptTarget(null, CHALLENGE, COURSE, NODE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("studentId");
    }

    @Test
    @DisplayName("an opening without challenge is a programming error")
    void requiresTheChallenge() {
        assertThatThrownBy(() -> new AttemptTarget(STUDENT, null, COURSE, NODE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("challengeId");
    }
}
