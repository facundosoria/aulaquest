package ar.edu.utn.frc.tup.p4.dtos.accounting;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.models.enums.LifeMovementType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LifeCreditedPayloadDtoTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new MappersConfig().objectMapper();
    }

    @Test
    @DisplayName("Deserializes snake_case wire JSON matching Accounting develop commit 10e31d85")
    void shouldDeserializeSnakeCasePayload() throws Exception {
        String json = """
                {
                  "student_id": "usr-student-001",
                  "course_id": "COURSE_PROG4_2026",
                  "lives_awarded": 2,
                  "current_lives": 5,
                  "movement_type": "LIFE_PURCHASE_CREDIT",
                  "source_reference_id": "4b68e982-f542-4f0e-b79f-6821d3f98284"
                }
                """;

        LifeCreditedPayloadDto dto = objectMapper.readValue(json, LifeCreditedPayloadDto.class);

        assertThat(dto.studentId()).isEqualTo("usr-student-001");
        assertThat(dto.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(dto.livesAwarded()).isEqualTo(2);
        assertThat(dto.currentLives()).isEqualTo(5);
        assertThat(dto.movementType()).isEqualTo(LifeMovementType.LIFE_PURCHASE_CREDIT);
        assertThat(dto.sourceReferenceId()).isEqualTo("4b68e982-f542-4f0e-b79f-6821d3f98284");
    }


    @Test
    @DisplayName("Ignores unknown extra fields gracefully")
    void shouldIgnoreUnknownFields() throws Exception {
        String json = """
                {
                  "student_id": "usr-student-003",
                  "course_id": "COURSE_PROG4_2026",
                  "lives_awarded": 0,
                  "current_lives": 3,
                  "movement_type": "LIFE_PURCHASE_CREDIT",
                  "source_reference_id": "6d8a01a4-1764-4120-d911-8043f51ba406",
                  "extra_unrecognized_field": "some-value"
                }
                """;

        LifeCreditedPayloadDto dto = objectMapper.readValue(json, LifeCreditedPayloadDto.class);

        assertThat(dto.studentId()).isEqualTo("usr-student-003");
        assertThat(dto.livesAwarded()).isZero();
    }

    @Test
    @DisplayName("Serializes to snake_case wire representation")
    void shouldSerializeToSnakeCase() throws Exception {
        LifeCreditedPayloadDto dto = new LifeCreditedPayloadDto(
                "usr-1", "course-1", 3, 3, LifeMovementType.LIFE_PURCHASE_CREDIT, "order-ref-1");

        String json = objectMapper.writeValueAsString(dto);

        assertThat(json).contains("\"student_id\":\"usr-1\"")
                .contains("\"course_id\":\"course-1\"")
                .contains("\"lives_awarded\":3")
                .contains("\"current_lives\":3")
                .contains("\"movement_type\":\"LIFE_PURCHASE_CREDIT\"")
                .contains("\"source_reference_id\":\"order-ref-1\"");
    }
}
