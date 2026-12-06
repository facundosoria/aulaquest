package com.utn.tpi.roadmap.gate;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.support.GateRoadmapFixture;
import com.utn.tpi.roadmap.support.GateRoadmapFixture.Built;
import com.utn.tpi.roadmap.support.GateRoadmapFixture.Profile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Base de los tests del gate sobre el roadmap de 150 nodos (T-20.4): arma el fixture una vez por clase
 * y deja a todos los alumnos con dos vidas libres, así el motivo de un bloqueo sale solo de las reglas.
 */
@SpringBootTest(properties = GateRoadmapTest.RECORD_SQL)
@Import(GateRoadmapFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class GateRoadmapTest {

    /** Propiedad que enchufa el contador de sentencias SQL a Hibernate. */
    static final String RECORD_SQL = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
            + "com.utn.tpi.roadmap.support.SqlStatementRecorder";

    @Autowired
    private GateService gate;

    @Autowired
    protected GateRoadmapFixture fixture;

    @MockitoBean
    private InventoryClient inventory;

    protected Built roadmap;

    @BeforeAll
    void buildRoadmap() {
        roadmap = OrganizationContext.withOrganization(TestOrganization.ID, () -> fixture.build(UUID.randomUUID()));
    }

    @BeforeEach
    void giveEveryStudentLives() {
        when(inventory.fetchLives(any(), any())).thenAnswer(call ->
                new StudentLives(call.getArgument(0), call.getArgument(1), 2, 0));
    }

    protected GateEvaluation gate(Built in, Profile student, UUID nodeId) {
        return gate.evaluate(in.courseCohortId(), nodeId, student.studentId());
    }

    protected GateEvaluation gate(Profile student, UUID nodeId) {
        return gate(roadmap, student, nodeId);
    }
}
