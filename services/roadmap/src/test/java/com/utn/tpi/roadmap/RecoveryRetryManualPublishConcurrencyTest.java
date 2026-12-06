package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import com.utn.tpi.roadmap.models.RecoveryJobTrigger;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryGenerationJobRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.recovery.RecoveryGenerationJobService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El reintento automático y la publicación manual del docente sobre el mismo
 * job y el mismo desafío, con el Motor frenado a mitad de cada consulta. El
 * reintento solo escribe si su reserva sigue intacta y el pedido manual no pisa
 * una reserva vigente, también cuando la publicación manual falla.
 */
@SpringBootTest
@DisplayName("Recuperación · reintento y publicación manual a la vez")
class RecoveryRetryManualPublishConcurrencyTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Espera máxima de cada paso. */
    private static final long WAIT_SECONDS = 10;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RecoveryGenerationJobService service;

    @Autowired
    private RecoveryGenerationJobRepository jobs;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID challengeId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("el docente no publica mientras el reintento tiene el job reservado; el reintento lo cierra")
    void manualPublishIsRefusedWhileTheRetryHoldsTheLease() throws Exception {
        UUID sectionId = section();
        UUID jobId = duePublishingJob(sectionId);
        Step retryMotor = Step.published(challengeId);
        motor(retryMotor);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> retry = pool.submit(() -> inOrganization(service::retryPending));
            retryMotor.awaitEntered();

            assertConflict(() -> inOrganization(() -> service.publish(jobId, challengeId, null, professor)));

            retryMotor.release();
            assertThat(retry.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        RecoveryGenerationJobEntity job = reload(jobId);
        assertThat(job.getStatus()).isEqualTo(RecoveryJobStatus.DONE);
        assertThat(recoveryNodes(sectionId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("si el reintento reservó el job mientras el Motor fallaba para el docente, el fallo manual no lo pisa")
    void failedManualPublishDoesNotOverwriteALeaseTakenMeanwhile() throws Exception {
        UUID sectionId = section();
        UUID jobId = duePublishingJob(sectionId);
        Step manualMotor = Step.unavailable();
        Step retryMotor = Step.published(challengeId);
        motor(manualMotor, retryMotor);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> manual = pool.submit(
                    () -> inOrganization(() -> service.publish(jobId, challengeId, null, professor)));
            manualMotor.awaitEntered();

            Future<Integer> retry = pool.submit(() -> inOrganization(service::retryPending));
            retryMotor.awaitEntered();
            UUID leaseId = reload(jobId).getPublishLeaseId();
            assertThat(leaseId).isNotNull();

            manualMotor.release();
            assertConflict(() -> manual.get(WAIT_SECONDS, TimeUnit.SECONDS));
            RecoveryGenerationJobEntity untouched = reload(jobId);
            assertThat(untouched.getAttempts()).isEqualTo(1);
            assertThat(untouched.getPublishLeaseId()).isEqualTo(leaseId);

            retryMotor.release();
            assertThat(retry.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        assertThat(reload(jobId).getStatus()).isEqualTo(RecoveryJobStatus.DONE);
        assertThat(recoveryNodes(sectionId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("si la reserva venció y el docente vuelve a publicar y falla, el reintento descarta su resultado")
    void retryDiscardsItsResultWhenAManualPublishOfTheSameChallengeFailedMeanwhile() throws Exception {
        UUID sectionId = section();
        UUID jobId = duePublishingJob(sectionId);
        Step retryMotor = Step.published(challengeId);
        Step manualMotor = Step.unavailable();
        motor(retryMotor, manualMotor);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> retry = pool.submit(() -> inOrganization(service::retryPending));
            retryMotor.awaitEntered();
            expireLease(jobId);

            manualMotor.release();
            var manual = inOrganization(() -> service.publish(jobId, challengeId, null, professor));
            assertThat(manual.status()).isEqualTo(RecoveryJobStatus.PUBLISHING);
            assertThat(manual.attempts()).isEqualTo(2);

            retryMotor.release();
            assertThat(retry.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        RecoveryGenerationJobEntity job = reload(jobId);
        assertThat(job.getStatus()).isEqualTo(RecoveryJobStatus.PUBLISHING);
        assertThat(job.getAttempts()).isEqualTo(2);
        assertThat(job.getNextAttemptAt()).isAfter(Instant.now());
        assertThat(job.getPublishLeaseId()).isNull();
        assertThat(job.getActiveSlot()).isEqualTo(sectionId);
        assertThat(recoveryNodes(sectionId)).isZero();
    }

    private void motor(Step... steps) {
        List<Step> script = List.of(steps);
        AtomicInteger calls = new AtomicInteger();
        when(motorCatalog.findChallenge(any())).thenAnswer(invocation -> {
            int call = calls.getAndIncrement();
            if (call >= script.size()) {
                throw new IllegalStateException("consulta al Motor no prevista: " + (call + 1));
            }
            return script.get(call).run();
        });
    }

    UUID duePublishingJob(UUID sectionId) {
        UUID roadmapId = inOrganization(() -> sections.findById(sectionId).orElseThrow().getRoadmap().getId());
        return inTransaction(() -> {
            Instant now = Instant.now();
            RecoveryGenerationJobEntity job = RecoveryGenerationJobEntity.queued(course, roadmapId, sectionId,
                    null, null, RecoveryJobTrigger.AUTO, RecoveryModality.THEORETICAL, now);
            job.setStatus(RecoveryJobStatus.PUBLISHING);
            job.setCurrentChallengeId(challengeId);
            job.setReviewedBy(professor);
            job.setAttempts(1);
            job.setNextAttemptAt(now.minusSeconds(1));
            return jobs.save(job).getId();
        });
    }

    /** Simula que la reserva venció mientras el Motor demoraba, sin anular su id. */
    private void expireLease(UUID jobId) {
        inTransaction(() -> {
            RecoveryGenerationJobEntity job = jobs.findByIdForUpdate(jobId).orElseThrow();
            job.setNextAttemptAt(Instant.now().minusSeconds(1));
            return null;
        });
    }

    RecoveryGenerationJobEntity reload(UUID jobId) {
        return inOrganization(() -> jobs.findById(jobId).orElseThrow());
    }

    private long recoveryNodes(UUID sectionId) {
        return inOrganization(() -> nodes.countRecoveryNodesInSection(sectionId));
    }

    private static void assertConflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .satisfies(failure -> {
                    Throwable cause = failure instanceof java.util.concurrent.ExecutionException
                            ? failure.getCause() : failure;
                    assertThat(cause).isInstanceOf(ApiException.class);
                    assertThat(((ApiException) cause).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                });
    }

    <T> T inTransaction(Supplier<T> action) {
        return inOrganization(() -> new TransactionTemplate(transactionManager).execute(status -> action.get()));
    }

    static <T> T inOrganization(Supplier<T> action) {
        return OrganizationContext.withOrganization(TestOrganization.ID, action);
    }

    UUID section() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professorHeaders())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private RequestPostProcessor professorHeaders() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }

    /** Una consulta al Motor que avisa al entrar y espera a que el test la suelte. */
    private static final class Step {

        private final CountDownLatch entered = new CountDownLatch(1);

        private final CountDownLatch released = new CountDownLatch(1);

        private final Supplier<Optional<MotorChallengeDetail>> result;

        private Step(Supplier<Optional<MotorChallengeDetail>> result) {
            this.result = result;
        }

        static Step published(UUID challengeId) {
            return new Step(() -> Optional.of(new MotorChallengeDetail(challengeId, "PUBLISHED",
                    NodeType.THEORETICAL_CHALLENGE, null)));
        }

        static Step unavailable() {
            return new Step(() -> {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "motor.catalog-unavailable");
            });
        }

        Optional<MotorChallengeDetail> run() throws InterruptedException {
            entered.countDown();
            if (!released.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("el test nunca soltó la consulta al Motor");
            }
            return result.get();
        }

        void awaitEntered() throws InterruptedException {
            assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        }

        void release() {
            released.countDown();
        }
    }
}
