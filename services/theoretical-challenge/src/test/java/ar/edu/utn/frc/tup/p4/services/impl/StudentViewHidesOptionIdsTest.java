package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.services.CalculatedDrawService;
import ar.edu.utn.frc.tup.p4.services.QuestionDrawService;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
import ar.edu.utn.frc.tup.p4.services.DraftReadPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * HU48 #4825 (FIX-5): los ids de opcion no llegan al alumno. En ordenar y emparejar el orden
 * cargado suele ser la clave: la lista visible se mezcla, y sus ids sin mezclar la delatarian.
 */
class StudentViewHidesOptionIdsTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("HU48 FIX-5: la vista del alumno no trae optionIds, leftIds, rightIds ni itemIds")
    void theStudentViewHasNoOptionIds() {
        final ContentReadPort contents = mock(ContentReadPort.class);
        final DraftReadPort drafts = mock(DraftReadPort.class);
        final StudentContentReader reader = new StudentContentReader(new ShuffleSeed("test-shuffle-secret"), contents, drafts, mock(CalculatedDrawService.class),
                Clock.systemUTC(), mock(ContentAccessGuard.class), mock(QuestionDrawService.class));
        final UUID contentId = UUID.randomUUID();
        final UUID attemptId = UUID.randomUUID();
        final AttemptAccess attempt = new AttemptAccess("student-hu48", contentId, attemptId,
                Instant.parse("2026-10-05T12:00:00Z"));
        when(drafts.open("student-hu48", attemptId)).thenReturn(attempt);
        when(drafts.present(eq(attempt), any())).thenReturn(Optional.empty());
        when(drafts.questionOrder(any(), any(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
        when(contents.read(contentId)).thenReturn(new ReadableContent(contentId, "teacher-hu48", 100, QuizMode.STANDARD, List.of(
                question(1L, "MULTIPLE_CHOICE", "{\"options\":[\"Java\",\"Go\"],\"option_ids\":[\"a\",\"b\"]}"),
                question(2L, "ORDERING", "{\"items\":[\"uno\",\"dos\",\"tres\"],\"item_ids\":[\"a\",\"b\",\"c\"]}"),
                question(3L, "MATCHING", "{\"left\":[\"Java\"],\"right\":[\"JVM\"],\"left_ids\":[\"a\"],\"right_ids\":[\"a\"]}"))));

        final StudentContentResponse response = reader.studentView("student-hu48", attemptId);

        final String serialized = MAPPER.writeValueAsString(response);
        assertThat(serialized).doesNotContain("option_ids", "item_ids", "left_ids", "right_ids");
        assertThat(response.questions()).extracting(StudentContentResponse.Question::payload)
                .allSatisfy(payload -> assertThat(payload.isObject()).isTrue());
    }

    private static ReadableContent.Question question(final Long versionId, final String type, final String payload) {
        final JsonNode node = MAPPER.readTree(payload);
        return new ReadableContent.Question(versionId, "Pregunta " + versionId, type, new BigDecimal("33.33"), node,
                MAPPER.readTree("{}"));
    }
}
