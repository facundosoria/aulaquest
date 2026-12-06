package com.utn.tpi.roadmap.load;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.support.GateRoadmapFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static com.utn.tpi.roadmap.load.GateLoadFixtureSeeder.COURSE_COHORT_ID;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GateLoadFixtureSeederTest {

    private final RoadmapRepository roadmaps = mock(RoadmapRepository.class);

    private final GateRoadmapFixture fixture = mock(GateRoadmapFixture.class);

    private final GateLoadFixtureSeeder seeder = new GateLoadFixtureSeeder(roadmaps, fixture);

    @Test
    @DisplayName("siembra el curso del script de k6 cuando todavía no tiene roadmap")
    void seedsTheCourseWhenItHasNoRoadmap() {
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(COURSE_COHORT_ID)).thenReturn(Optional.empty());

        seeder.run(null);

        verify(fixture).build(COURSE_COHORT_ID);
    }

    @Test
    @DisplayName("no duplica el roadmap si el curso ya lo tiene")
    void doesNotSeedTwice() {
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(COURSE_COHORT_ID))
                .thenReturn(Optional.of(new RoadmapEntity()));

        seeder.run(null);

        verify(fixture, never()).build(COURSE_COHORT_ID);
    }
}
