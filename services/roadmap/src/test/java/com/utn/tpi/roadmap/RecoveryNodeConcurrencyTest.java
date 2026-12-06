package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.BoundaryNodeGuard;
import com.utn.tpi.roadmap.services.GraphValidator;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisioningService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * v1.13: dos ediciones simultáneas no pueden dejar el roadmap sin ningún nodo de
 * recuperación. La comprobación se hace con el roadmap bloqueado y contra la base,
 * así la segunda edición ve el cambio que la primera acaba de confirmar.
 */
@SpringBootTest
@DisplayName("Nodo de recuperación obligatorio · concurrencia")
class RecoveryNodeConcurrencyTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Nodos, para comprobar cuántos quedan. */
    @Autowired
    private NodeRepository nodes;

    /** Validador espiado para ordenar la carrera entre las dos ediciones. */
    @MockitoSpyBean
    private GraphValidator validator;

    /** Guard espiado para frenar las ediciones antes de que tomen el lock. */
    @MockitoSpyBean
    private BoundaryNodeGuard boundaryGuard;

    /** Publicación espiada para frenarla con el job bloqueado y el roadmap todavía libre. */
    @MockitoSpyBean
    private RecoveryProvisioningService provisioning;

    /** Dueño de la cohorte (Courses/Tema 02). */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo de desafíos del Motor. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID challenge = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(challenge, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    void twoEditsCannotLeaveTheRoadmapWithoutRecovery() throws Exception {
        String unit = section();
        String first = recoveryChallenge(unit, 1);
        String second = recoveryChallenge(unit, 2);

        // La primera edición se frena dentro del validador, ya con el roadmap bloqueado:
        // si la comprobación ocurriera antes del lock, la segunda podría pasar igual.
        CountDownLatch firstInside = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstInside.countDown();
                if (!releaseFirst.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("la primera edición nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(validator).requireRecoveryNodeKeptOnUpdate(any(), any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> firstEdit = pool.submit(() -> patchToLlm(first));
            assertThat(firstInside.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Integer> secondEdit = pool.submit(() -> patchToLlm(second));
            // La segunda espera el lock del roadmap; sin el lock terminaría enseguida y las
            // dos ediciones dejarían el roadmap sin recuperación.
            assertThatThrownBy(() -> secondEdit.get(1, TimeUnit.SECONDS))
                    .isInstanceOf(TimeoutException.class);

            releaseFirst.countDown();

            assertThat(firstEdit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(secondEdit.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        } finally {
            pool.shutdownNow();
        }

        NodeEntity survivor = nodes.findById(UUID.fromString(first)).orElseThrow();
        assertThat(nodes.countRecoveryNodesExcludingIds(survivor.getSection().getRoadmap().getId(), List.of(UUID.randomUUID())))
                .isEqualTo(1);
    }

    @Test
    void twoPutsCannotLeaveTheRoadmapWithoutRecovery() throws Exception {
        String unit = section();
        String firstName = "Recuperación-A";
        String secondName = "Recuperación-B";
        String first = recoveryChallenge(unit, 1, firstName);
        String second = recoveryChallenge(unit, 2, secondName);

        CountDownLatch firstInside = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstInside.countDown();
                if (!releaseFirst.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("la primera edición nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(validator).requireRecoveryNodeKeptOnUpdate(any(), any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> firstEdit = pool.submit(() -> putToLlm(first, firstName, 1));
            if (!firstInside.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("primer PUT terminó con " + firstEdit.get());
            }
            Future<Integer> secondEdit = pool.submit(() -> putToLlm(second, secondName, 2));
            assertThatThrownBy(() -> secondEdit.get(1, TimeUnit.SECONDS))
                    .isInstanceOf(TimeoutException.class);
            releaseFirst.countDown();

            assertThat(firstEdit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(secondEdit.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        } finally {
            pool.shutdownNow();
        }
        NodeEntity survivor = nodes.findById(UUID.fromString(first)).orElseThrow();
        assertThat(nodes.countRecoveryNodesExcludingIds(survivor.getSection().getRoadmap().getId(),
                List.of(UUID.randomUUID()))).isEqualTo(1);
    }

    @Test
    @DisplayName("borrar una recuperación y publicar el job de la sección no se bloquean entre sí")
    void deletingRecoveryWhilePublishingTheJobDoesNotDeadlock() throws Exception {
        String unit = section();
        String doomed = recoveryChallenge(unit, 1);
        recoveryChallenge(unit, 2);
        UUID job = UUID.fromString(JsonPath.read(mvc.perform(post(API + "/sections/" + unit + "/recovery-jobs")
                        .with(professor())).andReturn().getResponse().getContentAsString(), "$.data.id"));
        UUID published = UUID.randomUUID();
        lenient().when(motorCatalog.findChallenge(published)).thenReturn(Optional.of(
                new MotorChallengeDetail(published, "PUBLISHED", NodeType.THEORETICAL_CHALLENGE, professor)));

        // La publicación se frena con el job ya bloqueado y antes de pedir el lock del roadmap.
        CountDownLatch publishing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            publishing.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("la publicación nunca se liberó");
            }
            return invocation.callRealMethod();
        }).when(provisioning).publish(any(), any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> publish = pool.submit(() -> mvc.perform(
                            post(API + "/recovery-jobs/" + job + "/publish").with(professor())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"challenge_id\":\"" + published + "\"}"))
                    .andReturn().getResponse().getStatus());
            assertThat(publishing.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Integer> deletion = pool.submit(() -> deleteNode(doomed));
            // El borrado espera el job antes de tocar el roadmap; si tomara el roadmap primero,
            // la publicación liberada quedaría esperándolo y Postgres abortaría una de las dos.
            assertThatThrownBy(() -> deletion.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown();

            assertThat(publish.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(204);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aRenameCannotOverwriteRecoveryTransferredWhileItWaited() throws Exception {
        String unit = section();
        String first = recoveryChallenge(unit, 1, "Recuperación-A");
        String second = recoveryChallenge(unit, 2, "Recuperación-B");
        assertThat(patchToLlm(second)).isEqualTo(200);

        // El PATCH de renombre carga el nodo (LLM) y se frena antes de leer la política vigente.
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                loaded.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("el renombre nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(boundaryGuard).requireEditable(any(), any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> rename = pool.submit(() -> patchName(second, "Nuevo-Nombre"));
            assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
            // Mientras espera, B pasa a recuperación y A deja de serlo.
            assertThat(patchToRecovery(second)).isEqualTo(200);
            assertThat(patchToLlm(first)).isEqualTo(200);
            release.countDown();

            assertThat(rename.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        // El renombre no puede volver a escribir la política LLM que cargó en memoria.
        assertThat(nodes.findById(UUID.fromString(second)).orElseThrow().getLivesPolicy())
                .isEqualTo(com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY);
    }

    @Test
    void aRenameOfANodeDeletedWhileItWaitedIs404() throws Exception {
        String unit = section();
        String first = recoveryChallenge(unit, 1, "Recuperación-A");
        String second = recoveryChallenge(unit, 2, "Recuperación-B");

        // El PATCH de renombre carga el nodo y se frena antes de leer la política vigente.
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                loaded.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("el renombre nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(boundaryGuard).requireEditable(any(), any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        MvcResult rename;
        try {
            Future<MvcResult> pending = pool.submit(() -> patchRename(second, "Nuevo-Nombre"));
            assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
            // Mientras espera, otra petición da de baja el nodo: queda A como recuperación.
            assertThat(deleteNode(second)).isEqualTo(204);
            release.countDown();

            rename = pending.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        // La entidad cargada antes ya no está vigente: se responde como en el resto del
        // servicio y no se sigue hasta romper el NOT NULL de lives_policy (500).
        assertThat(rename.getResponse().getStatus()).isEqualTo(404);
        String body = rename.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String code = JsonPath.read(body, "$.code");
        assertThat(code).isEqualTo("ROADMAP_NODE_NOT_FOUND");
        String detail = JsonPath.read(body, "$.detail");
        assertThat(detail).contains("no existe en este curso");
    }

    @Test
    void aRenameCannotOverwriteRecoveryTransferredAfterThePolicyRead() throws Exception {
        String unit = section();
        String first = recoveryChallenge(unit, 1, "Recuperación-A");
        String second = recoveryChallenge(unit, 2, "Recuperación-B");
        assertThat(patchToLlm(second)).isEqualTo(200);

        // El renombre de B (LLM) ya leyó la política y se frena antes de escribir el resto.
        CountDownLatch checked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                checked.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("el renombre nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(validator).requireLivesPolicyFits(any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> rename = pool.submit(() -> patchName(second, "Nuevo-Nombre"));
            assertThat(checked.await(5, TimeUnit.SECONDS)).isTrue();
            // Con la edición dentro del lock, la transferencia de la recuperación espera.
            Future<Integer> toRecovery = pool.submit(() -> patchToRecovery(second));
            assertThatThrownBy(() -> toRecovery.get(300, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            release.countDown();

            assertThat(rename.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(toRecovery.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            // Recién ahora A puede dejar de ser recuperación: B ya lo es en la base.
            assertThat(patchToLlm(first)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(nodes.findById(UUID.fromString(second)).orElseThrow().getLivesPolicy())
                .isEqualTo(com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY);
    }

    @Test
    void aMoveCannotOverwriteRecoveryTransferredWhileItWaited() throws Exception {
        String origin = section();
        String destination = section("Destino", 2);
        String first = recoveryChallenge(origin, 1, "Recuperación-A");
        String second = challengeNode(origin, 2, "Recuperación-B");

        // El move carga el nodo (LLM) y se frena antes de tomar el lock, con su entidad ya vieja.
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                loaded.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("el move nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(boundaryGuard).requireMovable(any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> move = pool.submit(() -> patchMove(second, destination));
            assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
            // Mientras espera, B queda como única recuperación y A deja de serlo.
            assertThat(patchToRecovery(second)).isEqualTo(200);
            assertThat(patchToLlm(first)).isEqualTo(200);
            release.countDown();

            assertThat(move.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        // El move no puede volver a escribir la política LLM que cargó en memoria: la entidad sólo
        // actualiza las columnas que cambió.
        assertThat(nodes.findById(UUID.fromString(second)).orElseThrow().getLivesPolicy())
                .isEqualTo(com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY);
    }

    @Test
    void anEditCannotRemoveRecoveryTransferredWhileItWaited() throws Exception {
        String unit = section();
        String first = recoveryChallenge(unit, 1, "Recuperación-A");
        String second = recoveryChallenge(unit, 2, "Recuperación-B");
        assertThat(patchToLlm(second)).isEqualTo(200);

        // El PUT carga el nodo y se frena antes de leer la política vigente.
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                loaded.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("el PUT nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(boundaryGuard).requireEditable(any(), any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> edit = pool.submit(() -> putChange(second, "Recuperación-B", 2, "LLM"));
            assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
            // Mientras espera, B pasa a recuperación y A deja de serlo.
            assertThat(patchToRecovery(second)).isEqualTo(200);
            assertThat(patchToLlm(first)).isEqualTo(200);
            release.countDown();

            assertThat(edit.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(nodes.findById(UUID.fromString(second)).orElseThrow().getLivesPolicy())
                .isEqualTo(com.utn.tpi.roadmap.models.LivesPolicy.RECOVERY);
    }

    @Test
    void twoReordersCannotDuplicatePositions() throws Exception {
        String unit = section();
        // Los tres nodos son LLM: el lock sólo puede venir del reordenamiento, no de sacar al
        // nodo de RECOVERY. Así el test falla si alguien se lleva la condición del sortOrder.
        String first = challengeNode(unit, 1, "Primera");
        String second = challengeNode(unit, 2, "Segunda");
        String third = challengeNode(unit, 3, "Tercera");

        // La primera edición se frena dentro del lock, como en los demás tests: sin la barrera
        // las dos podrían no llegar a competir y el test pasaría por casualidad.
        CountDownLatch firstInside = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstInside.countDown();
                if (!releaseFirst.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("el primer PUT nunca se liberó");
                }
            }
            return invocation.callRealMethod();
        }).when(validator).requireRecoveryNodeKeptOnUpdate(any(), any(), any(), any());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> firstEdit = pool.submit(() -> putToLlm(first, "Primera", 3));
            if (!firstInside.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("el primer PUT terminó con " + firstEdit.get());
            }
            // Los dos PUT reordenan la misma unidad: sin el lock, el segundo lee la lista de
            // hermanos anterior y las posiciones pueden quedar duplicadas o con huecos.
            Future<Integer> secondEdit = pool.submit(() -> putToLlm(third, "Tercera", 1));
            assertThatThrownBy(() -> secondEdit.get(1, TimeUnit.SECONDS))
                    .isInstanceOf(TimeoutException.class);
            releaseFirst.countDown();

            assertThat(firstEdit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(secondEdit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }

        // Se lee por la API: el hilo de test no tiene contexto de organización para la base.
        String roadmapBody = mvc.perform(get(API + "/courses/" + course).with(professor()))
                .andReturn().getResponse().getContentAsString();
        List<Integer> orders = JsonPath.read(roadmapBody,
                "$.data.sections[0].nodes[?(@.type != 'START' && @.type != 'END')].sort_order");
        assertThat(orders).doesNotHaveDuplicates();
    }

    private int patchName(String nodeId, String name) throws Exception {
        return patchRename(nodeId, name).getResponse().getStatus();
    }

    private MvcResult patchRename(String nodeId, String name) throws Exception {
        return mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\":\"" + name + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .andReturn();
    }

    private int patchToRecovery(String nodeId) throws Exception {
        return mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lives_policy\":\"RECOVERY\"}"))
                .andReturn().getResponse().getStatus();
    }

    private int putChange(String nodeId, String name, int sortOrder, String policy) throws Exception {
        String body = "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + name
                + "\",\"sort_order\":" + sortOrder + ",\"challenge_id\":\"" + challenge
                + "\",\"mandatory\":false,\"lives_policy\":\"" + policy + "\"}";
        return mvc.perform(put(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .andReturn().getResponse().getStatus();
    }

    private int putToLlm(String nodeId, String name, int sortOrder) throws Exception {
        String body = "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + name
                + "\",\"sort_order\":" + sortOrder + ",\"challenge_id\":\"" + challenge
                + "\",\"mandatory\":false,\"lives_policy\":\"LLM\"}";
        return mvc.perform(put(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .andReturn().getResponse().getStatus();
    }

    private int patchMove(String nodeId, String sectionId) throws Exception {
        return mvc.perform(patch(API + "/nodes/" + nodeId + "/section").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"section_id\":\"" + sectionId + "\"}")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .andReturn().getResponse().getStatus();
    }

    private int deleteNode(String nodeId) throws Exception {
        return mvc.perform(delete(API + "/nodes/" + nodeId).with(professor()))
                .andReturn().getResponse().getStatus();
    }

    private int patchToLlm(String nodeId) throws Exception {
        return mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lives_policy\":\"LLM\"}"))
                .andReturn().getResponse().getStatus();
    }

    private String challengeNode(String unit, int sortOrder, String name) throws Exception {
        return create(API + "/sections/" + unit + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + name
                        + "\",\"sort_order\":" + sortOrder + ",\"challenge_id\":\"" + challenge
                        + "\",\"mandatory\":false,\"lives_policy\":\"LLM\"}");
    }

    private String recoveryChallenge(String unit, int sortOrder) throws Exception {
        return recoveryChallenge(unit, sortOrder, "Recuperación-" + UUID.randomUUID());
    }

    private String recoveryChallenge(String unit, int sortOrder, String name) throws Exception {
        return create(API + "/sections/" + unit + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + name
                        + "\",\"sort_order\":" + sortOrder + ",\"challenge_id\":\"" + challenge
                        + "\",\"mandatory\":false,\"lives_policy\":\"RECOVERY\"}");
    }

    private String section() throws Exception {
        return section("Unidad", 1);
    }

    private String section(String name, int sortOrder) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + "}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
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
