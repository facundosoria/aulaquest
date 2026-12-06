package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisioningService;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisioningService.PublishOutcome;
import com.utn.tpi.roadmap.services.recovery.RecoveryStreamService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dos publicaciones simultáneas de recuperación en la misma sección (el pedido
 * del docente y el reintento automático, por ejemplo) dejan un solo nodo. La
 * segunda espera el lock del roadmap y, al entrar, ve el nodo de la primera.
 */
@SpringBootTest
@DisplayName("Publicación de recuperación · concurrencia")
class RecoveryPublishConcurrencyTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RecoveryProvisioningService provisioning;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private PlatformTransactionManager transactionManager;

    /** SSE espiado para frenar la primera publicación después de crear el nodo y antes del commit. */
    @MockitoSpyBean
    private RecoveryStreamService stream;

    /** Roadmaps espiados para ver que la segunda publicación queda dentro del lock, no en otro lado. */
    @MockitoSpyBean
    private RoadmapRepository roadmaps;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void twoPublishesLeaveASingleRecoveryNodeInTheSection() throws Exception {
        UUID sectionId = UUID.fromString(section());
        UUID roadmapId = inOrganization(() -> sections.findById(sectionId).orElseThrow().getRoadmap().getId());

        CountDownLatch firstInside = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstInside.countDown();
                if (!releaseFirst.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("la primera publicación nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(stream).publish(any(), any(), any());

        // La segunda llamada al lock es la de la segunda publicación: avisa al entrar
        // y al obtenerlo, así el test distingue "espera el lock" de "no arrancó".
        CountDownLatch secondAtLock = new CountDownLatch(1);
        CountDownLatch secondGotLock = new CountDownLatch(1);
        AtomicInteger locks = new AtomicInteger();
        doAnswer(invocation -> {
            boolean isSecond = locks.incrementAndGet() == 2;
            if (isSecond) {
                secondAtLock.countDown();
            }
            // El método es abstracto (@Query): la respuesta por defecto del spy
            // delega en el repositorio real.
            Object roadmap = mockingDetails(roadmaps).getMockCreationSettings()
                    .getDefaultAnswer().answer(invocation);
            if (isSecond) {
                secondGotLock.countDown();
            }
            return roadmap;
        }).when(roadmaps).findByIdForUpdate(any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<PublishOutcome> first = pool.submit(() -> publish(roadmapId, sectionId));
            assertThat(firstInside.await(5, TimeUnit.SECONDS)).isTrue();

            Future<PublishOutcome> second = pool.submit(() -> publish(roadmapId, sectionId));
            assertThat(secondAtLock.await(5, TimeUnit.SECONDS)).as("la segunda llegó al lock").isTrue();
            // Sin el lock, la segunda no vería el nodo sin confirmar de la primera y crearía otro.
            assertThat(secondGotLock.await(1, TimeUnit.SECONDS))
                    .as("la segunda espera dentro del lock del roadmap").isFalse();

            releaseFirst.countDown();
            assertThat(secondGotLock.await(10, TimeUnit.SECONDS)).isTrue();

            assertThat(first.get(10, TimeUnit.SECONDS).nodeCreated()).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS).nodeCreated()).isFalse();
        } finally {
            pool.shutdownNow();
        }

        assertThat(inOrganization(() -> nodes.countRecoveryNodesInSection(sectionId))).isEqualTo(1L);
    }

    private PublishOutcome publish(UUID roadmapId, UUID sectionId) {
        RecoveryGenerationJobEntity job = RecoveryGenerationJobEntity.queued(course, roadmapId, sectionId,
                null, null, null, RecoveryModality.PRACTICAL, Instant.now());
        ReflectionTestUtils.setField(job, "id", UUID.randomUUID());
        UUID challengeId = UUID.randomUUID();
        return inOrganization(() -> new TransactionTemplate(transactionManager)
                .execute(status -> provisioning.publish(job, challengeId, null, professor)));
    }

    private static <T> T inOrganization(java.util.function.Supplier<T> action) {
        return OrganizationContext.withOrganization(TestOrganization.ID, action);
    }

    private String section() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
