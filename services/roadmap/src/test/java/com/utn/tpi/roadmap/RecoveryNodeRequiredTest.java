package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.RecoveryGenerationJobRepository;
import com.utn.tpi.roadmap.services.recovery.ChallengeStartable;
import com.utn.tpi.roadmap.services.recovery.RecoveryProvisioningService;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * v1.13: el roadmap no puede quedar sin ningún nodo de recuperación de vida.
 * Borrar el último o sacarlo de {@code RECOVERY} responde 409
 * ({@code roadmap.recovery-node-required}), también al borrar la unidad que lo
 * contiene, y apagar la última recuperación iniciable responde igual.
 */
@SpringBootTest
@DisplayName("Nodo de recuperación obligatorio")
class RecoveryNodeRequiredTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Unidad del caso. */
    private static final String UNIT = "Unidad";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Nodos, para comprobar que una baja rechazada no borró nada. */
    @Autowired
    private NodeRepository nodes;

    /** Jobs de recuperación, para comprobar su cancelación. */
    @Autowired
    private RecoveryGenerationJobRepository jobs;

    /** Alta automática de la recuperación. */
    @Autowired
    private RecoveryProvisioningService provisioning;

    /** Dueño de la cohorte (Courses/Tema 02). */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Política de IA de Courses: sin stub responde false (cohorte sin IA). */
    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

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
    void deletingTheLastRecoveryNodeIsAllowed() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);

        mvc.perform(delete(API + "/nodes/" + recovery).with(professor()))
                .andExpect(status().isNoContent());

        assertThat(nodes.findById(UUID.fromString(recovery))).isEmpty();
    }

    @Test
    void deletingOneOfTwoRecoveryNodesIsAllowed() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);
        recoveryChallenge(unit, 2);

        mvc.perform(delete(API + "/nodes/" + recovery).with(professor()))
                .andExpect(status().isNoContent());

        assertThat(nodes.findById(UUID.fromString(recovery))).isEmpty();
    }

    @Test
    void deletingANodeThatIsNotRecoveryIsAllowedWithOrWithoutRecovery() throws Exception {
        String unit = section(UNIT, 1);
        String content = contentNode(unit);

        mvc.perform(delete(API + "/nodes/" + content).with(professor()))
                .andExpect(status().isNoContent());
    }

    @Test
    void takingTheLastRecoveryNodeOutOfRecoveryIs409() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);

        mvc.perform(patch(API + "/nodes/" + recovery).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lives_policy\":\"LLM\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_RECOVERY_NODE_REQUIRED"));

        NodeEntity stored = nodes.findById(UUID.fromString(recovery)).orElseThrow();
        assertThat(stored.getLivesPolicy()).isEqualTo(LivesPolicy.RECOVERY);
    }

    @Test
    void changingTheLastRecoveryNodeIntoAnotherTypeIs409() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);

        mvc.perform(put(API + "/nodes/" + recovery).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"Recuperación como lectura\",\"sort_order\":1,"
                                + "\"mandatory\":false,\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_RECOVERY_NODE_REQUIRED"));
    }

    @Test
    void takingOneOfTwoRecoveryNodesOutOfRecoveryIsAllowed() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);
        recoveryChallenge(unit, 2);

        mvc.perform(patch(API + "/nodes/" + recovery).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lives_policy\":\"LLM\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lives_policy").value("LLM"));
    }

    @Test
    void deletingTheWholeUnitWithTheLastRecoveryNodeIsRejected() throws Exception {
        String unit = section(UNIT, 1);
        recoveryChallenge(unit, 1);

        // La unidad se lleva sus nodos: borrarla tampoco puede dejar el roadmap sin recuperación.
        mvc.perform(delete(API + "/sections/" + unit).with(professor()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_RECOVERY_NODE_REQUIRED"));
    }

    @Test
    @DisplayName("borrar una unidad con recuperación deja pasar si queda otra")
    void deletingAUnitWithRecoveryIsAllowedWhenAnotherOneRemains() throws Exception {
        String first = section(UNIT, 1);
        recoveryChallenge(first, 1);
        String second = section("Otra", 2);
        recoveryChallenge(second, 1);

        mvc.perform(delete(API + "/sections/" + first).with(professor()))
                .andExpect(status().isNoContent());
    }

    @Test
    void turningOffTheLastStartableRecoveryNodeIs409() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);

        mvc.perform(patch(API + "/nodes/" + recovery + "/availability").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_RECOVERY_NODE_REQUIRED"));

        assertThat(nodes.findById(UUID.fromString(recovery)).orElseThrow().isAvailable()).isTrue();
    }

    @Test
    void turningOffOneOfTwoRecoveryNodesIsAllowedAndTheSecondIs409() throws Exception {
        String unit = section(UNIT, 1);
        String first = recoveryChallenge(unit, 1);
        String second = recoveryChallenge(unit, 2);

        mvc.perform(patch(API + "/nodes/" + first + "/availability").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + second + "/availability").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_RECOVERY_NODE_REQUIRED"));
    }

    @Test
    void turningTheRecoveryNodeBackOnIsAllowed() throws Exception {
        String unit = section(UNIT, 1);
        String first = recoveryChallenge(unit, 1);
        String second = recoveryChallenge(unit, 2);
        mvc.perform(patch(API + "/nodes/" + first + "/availability").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + first + "/availability").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                .andExpect(status().isOk());

        assertThat(nodes.findById(UUID.fromString(second)).orElseThrow().isAvailable()).isTrue();
    }

    @Test
    void validationSaysMissingRecoveryWhenTheOnlyOneIsOff() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);
        // Un nodo apagado que quedó guardado antes de la regla: el estado se fuerza en la base.
        NodeEntity stored = nodes.findById(UUID.fromString(recovery)).orElseThrow();
        stored.setAvailable(false);
        nodes.save(stored);

        mvc.perform(get(API + "/courses/" + course + "/validation").with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.problems[0].code").value("missing_recovery"));
    }

    @Test
    void validationSaysMissingRecoveryWhenTheChallengeWasRetired() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);
        // La marca la pone el Motor: no se puede rechazar, pero tiene que quedar visible.
        NodeEntity stored = nodes.findById(UUID.fromString(recovery)).orElseThrow();
        stored.setChallengeUnavailable(true);
        nodes.save(stored);

        mvc.perform(get(API + "/courses/" + course + "/validation").with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.problems[0].code").value("missing_recovery"));
    }

    @Test
    void deletingTheUnitWithTheOnlyRecoveryNodeOffIsRejected() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);
        NodeEntity stored = nodes.findById(UUID.fromString(recovery)).orElseThrow();
        stored.setAvailable(false);
        nodes.save(stored);

        // La baja de la unidad decide igual que la del nodo: la política manda, no la bandera.
        mvc.perform(delete(API + "/sections/" + unit).with(professor()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_RECOVERY_NODE_REQUIRED"));
    }

    @Test
    @DisplayName("borrar la última recuperación cancela el job activo y el alta automática no la recrea")
    void deletingTheLastRecoveryCancelsTheJobAndDoesNotRespawn() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);
        UUID job = startManualJob(unit);

        mvc.perform(delete(API + "/nodes/" + recovery).with(professor()))
                .andExpect(status().isNoContent());

        assertThat(jobs.findById(job).orElseThrow().getStatus()).isEqualTo(RecoveryJobStatus.CANCELLED);
        provisioning.handleStartable(new ChallengeStartable(course, null, UUID.fromString(unit), null,
                challenge, RecoveryModality.PRACTICAL));
        assertThat(nodes.countRecoveryNodesInSection(UUID.fromString(unit))).isZero();
        assertThat(jobs.existsBySectionIdAndActiveSlotIsNotNull(UUID.fromString(unit))).isFalse();
    }

    @Test
    @DisplayName("borrar una recuperación cuando queda otra en la sección conserva el job activo")
    void deletingOneOfTwoRecoveryNodesKeepsTheJob() throws Exception {
        String unit = section(UNIT, 1);
        String recovery = recoveryChallenge(unit, 1);
        recoveryChallenge(unit, 2);
        UUID job = startManualJob(unit);

        mvc.perform(delete(API + "/nodes/" + recovery).with(professor()))
                .andExpect(status().isNoContent());

        assertThat(jobs.findById(job).orElseThrow().getStatus()).isEqualTo(RecoveryJobStatus.QUEUED);
    }

    @Test
    @DisplayName("un examen no admite efectos de ítem: 409 node.exam-no-items")
    void examNodeRejectsItemEffects() throws Exception {
        String unit = section(UNIT, 1);
        String exam = create(API + "/sections/" + unit + "/nodes",
                "{\"type\":\"EXAM\",\"name\":\"Parcial\",\"sort_order\":1,\"mandatory\":false,"
                        + "\"lives_policy\":\"STANDARD\",\"time_limit_minutes\":30}");

        mvc.perform(patch(API + "/nodes/" + exam + "/allowed-item-effects").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_item_effects\":[\"ABSORB_FAILURE\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_EXAM_NO_ITEMS"));
        mvc.perform(patch(API + "/nodes/" + exam + "/allowed-item-effects").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_item_effects\":[]}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("un código de efecto de ítem desconocido es 400 node.item-effect-invalid")
    void unknownItemEffectIs400() throws Exception {
        String unit = section(UNIT, 1);
        String node = recoveryChallenge(unit, 1);

        mvc.perform(patch(API + "/nodes/" + node + "/allowed-item-effects").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_item_effects\":[\"LIFE_POTION\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_ITEM_EFFECT_INVALID"));
    }

    @Test
    @DisplayName("crear o editar un nodo con ai_roles en una cohorte sin IA es 409 node.ai-not-available")
    void aiRolesOnACohortWithoutAiIs409() throws Exception {
        String unit = section(UNIT, 1);
        String body = "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Con-IA\",\"sort_order\":1,"
                + "\"challenge_id\":\"" + challenge + "\",\"mandatory\":false,\"lives_policy\":\"LLM\","
                + "\"ai_roles\":[\"TUTOR\"]}";

        mvc.perform(post(API + "/sections/" + unit + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_NOT_AVAILABLE"));

        String node = recoveryChallenge(unit, 2);
        mvc.perform(put(API + "/nodes/" + node).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"LLM\"", "\"RECOVERY\"")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_NOT_AVAILABLE"));
    }

    private UUID startManualJob(String unit) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + unit + "/recovery-jobs").with(professor()))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private String recoveryChallenge(String unit, int sortOrder) throws Exception {
        return create(API + "/sections/" + unit + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Recuperación-" + UUID.randomUUID()
                        + "\",\"sort_order\":" + sortOrder + ",\"challenge_id\":\"" + challenge
                        + "\",\"mandatory\":false,\"lives_policy\":\"RECOVERY\"}");
    }

    private String contentNode(String unit) throws Exception {
        return create(API + "/sections/" + unit + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"mandatory\":false}");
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
