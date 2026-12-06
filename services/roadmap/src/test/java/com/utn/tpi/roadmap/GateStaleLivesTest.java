package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryProperties;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.InventoryDtos.InventoryView;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.InventoryService;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.InventoryHttpScenario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * HU-16 CA3, T-31.4: el Gate nunca habilita con un dato viejo de vidas.
 * El Gate lee las vidas con la caché corta del {@code HttpInventoryClient}
 * real (contra un Accounting guionado y un reloj manual); el último dato
 * conocido de 24 h es solo de la pantalla de inventario y el Gate lo ignora.
 */
@SpringBootTest
@Import(GateStaleLivesTest.ScriptedAccounting.class)
class GateStaleLivesTest {

    /** Vigencia de la caché corta del cliente, como el default de {@code cacheTtl}. */
    private static final Duration CACHE_TTL = Duration.ofSeconds(30);

    /** Reloj manual de Caffeine, en nanosegundos, compartido por el contexto. */
    private static final AtomicLong CLOCK = new AtomicLong();

    @Autowired
    private InventoryHttpScenario accounting;

    @Autowired
    private GateService gate;

    @Autowired
    private InventoryService inventoryScreen;

    @Autowired
    private GraphService graph;

    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cohorte propia de cada test: la caché no se cruza entre tests. */
    private final UUID course = UUID.randomUUID();

    /** Alumno propio de cada test. */
    private final UUID student = UUID.randomUUID();

    /** Desafío estándar, que consulta vidas. */
    private UUID node;

    /**
     * Accounting guionado con la caché corta real del cliente.
     */
    @TestConfiguration
    static class ScriptedAccounting {

        /**
         * @param properties configuración externa del cliente
         * @return Accounting guionado con caché de 30 s y reloj manual
         */
        @Bean
        InventoryHttpScenario staleLivesScenario(InventoryProperties properties) {
            return new InventoryHttpScenario(properties, CACHE_TTL, CLOCK::get);
        }

        /**
         * @param scenario Accounting guionado
         * @return el cliente HTTP real que usan el Gate y la pantalla
         */
        @Bean
        @Primary
        InventoryClient staleLivesInventoryClient(InventoryHttpScenario scenario) {
            return scenario.client();
        }

        /**
         * @return dueño de cohorte fijo, para crear el grafo
         */
        @Bean
        @Primary
        CohortOwnershipClient staleLivesOwnership() {
            return new FixedOwnershipClient();
        }

        /**
         * @return catálogo del Motor fijo, para crear el desafío
         */
        @Bean
        @Primary
        MotorCatalogClient staleLivesMotorCatalog() {
            return new FixedMotorCatalogClient();
        }
    }

    @BeforeEach
    void setUp() {
        accounting.reset();
        UUID section = graph.createSection(course, new SectionRequest("Unidad " + UUID.randomUUID(), 1)).id();
        node = graph.createNode(section, new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"Desafío " + UUID.randomUUID(),1,UUID.randomUUID(),true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(course);
        enrollment.setStudentId(student);
        enrollment.setActive(true);
        studentCourses.save(enrollment);
    }

    @Test
    @DisplayName("Caché vigente: con Accounting caído, el Gate decide con la lectura de hace segundos")
    void freshCacheStillDecides() {
        accounting.setLives(2, 0);
        assertThat(gate.evaluate(course, node, student).eligible()).isTrue();

        accounting.setUnavailable();
        CLOCK.addAndGet(CACHE_TTL.minusSeconds(1).toNanos());

        GateEvaluation evaluation = gate.evaluate(course, node, student);
        assertThat(evaluation.eligible()).isTrue();
        assertThat(evaluation.reason()).isNull();
    }

    @Test
    @DisplayName("Caché vencida: el Gate responde origin_unavailable aunque la pantalla muestre el dato viejo")
    void expiredCacheNeverEnablesWithTheStaleData() {
        accounting.setLives(2, 0);
        assertThat(gate.evaluate(course, node, student).eligible()).isTrue();
        inventoryScreen.inventoryFor(course, student);

        accounting.setUnavailable();
        CLOCK.addAndGet(CACHE_TTL.plusSeconds(1).toNanos());

        InventoryView screen = inventoryScreen.inventoryFor(course, student);
        assertThat(screen.stale()).isTrue();
        assertThat(screen.freeLives()).isEqualTo(2);

        GateEvaluation evaluation = gate.evaluate(course, node, student);
        assertThat(evaluation.eligible()).isFalse();
        assertThat(evaluation.reason()).isEqualTo(GateReason.ORIGIN_UNAVAILABLE);
    }

    @Test
    @DisplayName("Sin caché: con Accounting caído, el Gate responde origin_unavailable y la pantalla no tiene dato")
    void noCacheIsOriginUnavailable() {
        accounting.setUnavailable();

        GateEvaluation evaluation = gate.evaluate(course, node, student);
        assertThat(evaluation.eligible()).isFalse();
        assertThat(evaluation.reason()).isEqualTo(GateReason.ORIGIN_UNAVAILABLE);
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> inventoryScreen.inventoryFor(course, student))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}
