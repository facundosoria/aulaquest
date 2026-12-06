package com.utn.tpi.roadmap.services.recovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink.BadgesChanged;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink.RoadmapsChanged;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * #508: los avisos del staff del curso solo invalidan. Dicen qué cambió y dónde, con los nombres del contrato
 * en snake_case, y no llevan los datos del recurso.
 */
class CourseEventSinkTest {

    private final ObjectMapper json = new ObjectMapper();

    private final UUID course = UUID.randomUUID();

    private final UUID roadmap = UUID.randomUUID();

    private final UUID badge = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    /** Un sink que anota lo que le publican. */
    private record Published(UUID course, String event, Object payload) {
    }

    private static CourseEventSink recording(List<Published> into) {
        return (courseCohortId, event, payload) -> into.add(new Published(courseCohortId, event, payload));
    }

    @Test
    @DisplayName("roadmapsChanged publica roadmaps_changed con el cambio y el roadmap")
    void roadmapsChangedPublishesTheEventWithTheRoadmap() {
        List<Published> published = new ArrayList<>();

        recording(published).roadmapsChanged(course, "created", roadmap);

        assertThat(published).containsExactly(
                new Published(course, "roadmaps_changed", new RoadmapsChanged("created", roadmap)));
    }

    @Test
    @DisplayName("badgesChanged publica badges_changed con la insignia y el alumno")
    void badgesChangedPublishesTheEventWithTheBadgeAndTheStudent() {
        List<Published> published = new ArrayList<>();

        recording(published).badgesChanged(course, "awarded", badge, student);

        assertThat(published).containsExactly(
                new Published(course, "badges_changed", new BadgesChanged("awarded", badge, student)));
    }

    @Test
    @DisplayName("el cuerpo de roadmaps_changed va en snake_case y omite lo que no se conoce")
    void roadmapsChangedBodyIsSnakeCaseWithoutNulls() throws Exception {
        assertThat(json.writeValueAsString(new RoadmapsChanged("archived", roadmap)))
                .isEqualTo("{\"change\":\"archived\",\"roadmap_id\":\"" + roadmap + "\"}");
        assertThat(json.writeValueAsString(new RoadmapsChanged("settings", null)))
                .isEqualTo("{\"change\":\"settings\"}");
    }

    @Test
    @DisplayName("el cuerpo de badges_changed va en snake_case y omite lo que no se conoce")
    void badgesChangedBodyIsSnakeCaseWithoutNulls() throws Exception {
        assertThat(json.writeValueAsString(new BadgesChanged("awarded", null, student)))
                .isEqualTo("{\"change\":\"awarded\",\"student_id\":\"" + student + "\"}");
        assertThat(json.writeValueAsString(new BadgesChanged("catalog", badge, null)))
                .isEqualTo("{\"change\":\"catalog\",\"badge_id\":\"" + badge + "\"}");
    }

    @Test
    @DisplayName("sin stream (NONE) publicar no hace nada y no falla")
    void noneDoesNothing() {
        assertThatCode(() -> {
            CourseEventSink.NONE.roadmapsChanged(course, "created", roadmap);
            CourseEventSink.NONE.badgesChanged(course, "catalog", badge, null);
        }).doesNotThrowAnyException();
    }
}
