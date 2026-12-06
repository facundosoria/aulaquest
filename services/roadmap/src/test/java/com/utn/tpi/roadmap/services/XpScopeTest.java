package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Ámbito de XP por curso o por roadmap explícito. */
class XpScopeTest {

    /** La ruta por curso mide siempre el total del curso, aunque el roadmap use XP propio. */
    @Test
    void courseRouteKeepsCourseXpScope() {
        UUID courseId = UUID.randomUUID();
        UUID roadmapId = UUID.randomUUID();
        RoadmapRef ref = RoadmapRef.primaryOf(courseId, roadmapId);
        RoadmapEntity roadmap = mock(RoadmapEntity.class);
        when(roadmap.getProgressScope()).thenReturn(ProgressScope.ROADMAP);
        when(roadmap.getCourseCohortId()).thenReturn(courseId);
        when(roadmap.getId()).thenReturn(roadmapId);

        assertThat(XpScope.of(ref, roadmap)).isEqualTo(XpScope.ofCourse(courseId));
    }

    /** La ruta por id respeta el modo ROADMAP configurado para su roadmap. */
    @Test
    void roadmapRouteUsesItsOwnXpScopeWhenConfigured() {
        UUID courseId = UUID.randomUUID();
        UUID roadmapId = UUID.randomUUID();
        RoadmapRef ref = new RoadmapRef(courseId, roadmapId, true);
        RoadmapEntity roadmap = mock(RoadmapEntity.class);
        when(roadmap.getProgressScope()).thenReturn(ProgressScope.ROADMAP);
        when(roadmap.getCourseCohortId()).thenReturn(courseId);
        when(roadmap.getId()).thenReturn(roadmapId);

        assertThat(XpScope.of(ref, roadmap)).isEqualTo(new XpScope(courseId, roadmapId));
    }
}
