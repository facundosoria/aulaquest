package com.utn.tpi.roadmap.load;

import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.support.GateRoadmapFixture;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Siembra el roadmap de 150 nodos de T-20.4 al arrancar con el perfil {@code load}, para que
 * {@code performance/k6/gate-eligibility.js} tenga qué consultar. Si el curso ya tiene roadmap, no hace nada.
 */
@Component
@Profile("load")
@Import(GateRoadmapFixture.class)
public class GateLoadFixtureSeeder implements ApplicationRunner {

    /** Curso del fixture; el mismo que usa el script de k6. */
    public static final UUID COURSE_COHORT_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    private final RoadmapRepository roadmaps;

    private final GateRoadmapFixture fixture;

    public GateLoadFixtureSeeder(RoadmapRepository roadmaps, GateRoadmapFixture fixture) {
        this.roadmaps = roadmaps;
        this.fixture = fixture;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (roadmaps.findByCourseCohortIdAndPrimaryTrue(COURSE_COHORT_ID).isEmpty()) {
            fixture.build(COURSE_COHORT_ID);
        }
    }
}
