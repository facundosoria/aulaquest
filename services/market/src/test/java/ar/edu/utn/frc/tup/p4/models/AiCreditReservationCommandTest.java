package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AiCreditReservationCommand: record properties and accessors")
class AiCreditReservationCommandTest {

    @Test
    @DisplayName("Holds all command parameters correctly")
    void holdsAllCommandParameters() {
        UUID orgId = UUID.randomUUID();
        UUID llmOrderId = UUID.randomUUID();
        UUID poolId = UUID.randomUUID();

        AiCreditReservationCommand cmd = new AiCreditReservationCommand(
                orgId, "course-1", "student-1", llmOrderId,
                AiCreditSourceType.ORDER, "42", "10", poolId, 50
        );

        assertThat(cmd.organizationId()).isEqualTo(orgId);
        assertThat(cmd.courseId()).isEqualTo("course-1");
        assertThat(cmd.studentId()).isEqualTo("student-1");
        assertThat(cmd.llmOrderId()).isEqualTo(llmOrderId);
        assertThat(cmd.sourceType()).isEqualTo(AiCreditSourceType.ORDER);
        assertThat(cmd.sourceId()).isEqualTo("42");
        assertThat(cmd.offerRef()).isEqualTo("10");
        assertThat(cmd.capacityPoolId()).isEqualTo(poolId);
        assertThat(cmd.creditsQuantity()).isEqualTo(50);
    }
}
