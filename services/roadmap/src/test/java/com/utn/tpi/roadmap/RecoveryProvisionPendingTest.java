package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.services.CourseSectionsReconciliationService;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisionPending;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisionPending.Entry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** El almacén de secciones con la recuperación sin decidir, contra la tabla real de {@code V121}. */
@SpringBootTest
@DisplayName("Secciones con recuperación pendiente")
class RecoveryProvisionPendingTest {

    private static final boolean DOCKER_AVAILABLE = DockerClientFactory.instance().isDockerAvailable();

    private static final GenericContainer<?> POSTGRES = new GenericContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withEnv("POSTGRES_DB", "roadmap")
            .withEnv("POSTGRES_USER", "roadmap")
            .withEnv("POSTGRES_PASSWORD", "roadmap")
            .withExposedPorts(5432);

    static {
        if (DOCKER_AVAILABLE) {
            POSTGRES.start();
        }
    }

    /** Apunta la aplicación al contenedor para que Flyway aplique el esquema real (ON CONFLICT no existe en H2). */
    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        if (DOCKER_AVAILABLE) {
            registry.add("spring.datasource.url", () -> "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                    + POSTGRES.getMappedPort(5432) + "/roadmap");
            registry.add("spring.datasource.username", () -> "roadmap");
            registry.add("spring.datasource.password", () -> "roadmap");
        }
    }

    @Autowired
    private RecoveryProvisionPending pending;

    @Autowired
    private CourseSectionsReconciliationService reconciliation;

    @Autowired
    private GraphService graph;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private final UUID organization = UUID.randomUUID();

    private UUID first;

    private UUID second;

    @BeforeEach
    void twoUnits() {
        assumeTrue(DOCKER_AVAILABLE, "Docker es necesario para probar la tabla en PostgreSQL");
        UUID cohort = UUID.randomUUID();
        reconciliation.reconcile(cohort, List.of(
                new CourseSection(UUID.randomUUID(), "Uno", 0),
                new CourseSection(UUID.randomUUID(), "Dos", 1)));
        List<SectionResponse> units = graph.getRoadmap(cohort).sections();
        first = units.get(0).id();
        second = units.get(1).id();
        jdbc.update("DELETE FROM recovery_provision_pending");
    }

    @Test
    void marcarDosVecesDejaUnaSolaFila() {
        pending.mark(first, organization);
        pending.mark(first, organization);

        assertThat(pending.oldest(10)).containsExactly(new Entry(first, organization));
    }

    @Test
    void devuelveLasMasAntiguasPrimeroYRespetaElLimite() {
        pending.mark(first, organization);
        jdbc.update("UPDATE recovery_provision_pending SET created_at = now() - interval '1' hour");
        pending.mark(second, organization);

        assertThat(pending.oldest(10)).extracting(Entry::sectionId).containsExactly(first, second);
        assertThat(pending.oldest(1)).extracting(Entry::sectionId).containsExactly(first);
    }

    @Test
    void quitarLaMarcaLaSacaDeLaLista() {
        pending.mark(first, organization);
        pending.mark(second, organization);

        pending.clear(first);

        assertThat(pending.oldest(10)).extracting(Entry::sectionId).containsExactly(second);
    }

    @Test
    void borrarLaSeccionBorraSuMarca() {
        pending.mark(first, organization);

        jdbc.update("DELETE FROM node WHERE section_id = ?", first);
        jdbc.update("DELETE FROM section WHERE id = ?", first);

        assertThat(pending.oldest(10)).isEmpty();
    }
}
