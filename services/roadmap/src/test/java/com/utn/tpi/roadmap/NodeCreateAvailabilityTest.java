package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Alta de un nodo y su disponibilidad inicial. {@code available} es solo la intención del
 * profesor: sin el campo el nodo nace disponible, y un desafío en borrador no lo apaga ni
 * rechaza el pedido; lo frena {@code challenge_published}, el espejo del estado en el Motor.
 * Pedirlo no disponible en el cuerpo se respeta. Base real (Flyway en H2); Motor y pertenencia, dobles de Mockito.
 */
@SpringBootTest
@DisplayName("Alta de nodo con disponibilidad inicial")
class NodeCreateAvailabilityTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Campo del cuerpo que pide el nodo no disponible. */
    private static final String UNAVAILABLE = ",\"available\":false";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    /** Curso con una unidad; el Motor conoce cualquier desafío como publicado del profesor. */
    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        lenient().when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of());
        challengesAre("PUBLISHED");
        section = createSection();
    }

    private void challengesAre(String status) {
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), status, NodeType.THEORETICAL_CHALLENGE, professor)));
    }

    @Nested
    @DisplayName("con el desafío en borrador")
    class DraftChallenge {

        @Test
        @DisplayName("sin el campo, el nodo nace disponible pero sin publicar")
        void createNode_should_beAvailableButNotPublished_when_theChallengeIsDraftAndTheFieldIsAbsent()
                throws Exception {
            challengesAre("DRAFT");

            String nodeId = idOf(createNode(challengeBody("Borrador sin campo", ""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(true))
                    .andExpect(jsonPath("$.data.challenge_published").value(false)));

            assertThat(availableInRoadmap(nodeId)).isTrue();
            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }

        @Test
        @DisplayName("pedirlo disponible ya no se rechaza: nace disponible y sin publicar")
        void createNode_should_beCreated_when_theChallengeIsDraftAndAvailableIsTrue() throws Exception {
            challengesAre("DRAFT");

            String nodeId = idOf(createNode(challengeBody("Borrador disponible", ",\"available\":true"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(true))
                    .andExpect(jsonPath("$.data.challenge_published").value(false)));

            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }

        @Test
        @DisplayName("el profesor puede habilitar el nodo aunque el desafío siga en borrador")
        void updateAvailability_should_enableIt_when_theChallengeIsDraft() throws Exception {
            challengesAre("DRAFT");
            String nodeId = idOf(createNode(challengeBody("Borrador a habilitar", UNAVAILABLE))
                    .andExpect(status().isCreated()));

            mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                    .andExpect(status().isOk());

            assertThat(availableInRoadmap(nodeId)).isTrue();
            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }

        @Test
        @DisplayName("apagar el nodo no toca el espejo del Motor")
        void updateAvailability_should_notTouchTheMirror_when_theTeacherTurnsItOff() throws Exception {
            challengesAre("DRAFT");
            String nodeId = idOf(createNode(challengeBody("Se apaga", "")).andExpect(status().isCreated()));

            mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                    .andExpect(status().isOk());

            assertThat(availableInRoadmap(nodeId)).isFalse();
            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }
    }

    @Nested
    @DisplayName("con el desafío publicado")
    class PublishedChallenge {

        @Test
        @DisplayName("el nodo nace disponible y publicado")
        void createNode_should_bePublished_when_theChallengeIsPublished() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Publicado", ""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.challenge_published").value(true)));

            assertThat(publishedInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("un contenido sin desafío nace publicado")
        void createNode_should_bePublished_when_theNodeHasNoChallenge() throws Exception {
            createNode("{\"type\":\"CONTENT\",\"name\":\"Lectura\",\"sort_order\":1,\"mandatory\":false,"
                    + "\"lives_policy\":\"STANDARD\",\"available\":false}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.challenge_published").value(true));
        }
    }

    @Nested
    @DisplayName("cuando Motor no responde")
    class MotorOutage {

        @Test
        void updateAvailability_should_notNeedTheMotor_when_motorIsDown() throws Exception {
            challengesAre("DRAFT");
            String nodeId = idOf(createNode(challengeBody("Borrador", UNAVAILABLE))
                    .andExpect(status().isCreated()));
            motorIsDown();

            mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                    .andExpect(status().isOk());

            assertThat(nodes.findById(UUID.fromString(nodeId)).orElseThrow().isAvailable()).isTrue();
        }

        @Test
        void createNode_should_return503AndNotPersist_when_motorIsDown() throws Exception {
            long before = nodes.count();
            motorIsDown();

            createNode(challengeBody("Estado desconocido", ""))
                    .andExpect(status().isServiceUnavailable());

            assertThat(nodes.count()).isEqualTo(before);
        }

        @Test
        void updateAvailability_should_notNeedTheMotorEvenWhenAlreadyAvailable_when_motorIsDown()
                throws Exception {
            String nodeId = idOf(createNode(challengeBody("Publicado", ""))
                    .andExpect(status().isCreated()));
            motorIsDown();

            mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                    .andExpect(status().isOk());
        }

        @Test
        void updateAvailability_should_allowDisabling_when_motorIsDown() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Publicado", ""))
                    .andExpect(status().isCreated()));
            motorIsDown();
            clearInvocations(motorCatalog);

            mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                    .andExpect(status().isOk());

            verify(motorCatalog, times(0)).findChallenge(any());
            assertThat(nodes.findById(UUID.fromString(nodeId)).orElseThrow().isAvailable()).isFalse();
        }

        @Test
        void createNode_should_reuseValidatedDetail_when_aSecondCallWouldFail() throws Exception {
            when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(new MotorChallengeDetail(
                    UUID.randomUUID(), "DRAFT", NodeType.THEORETICAL_CHALLENGE, professor)))
                    .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor offline")));
            clearInvocations(motorCatalog);

            String nodeId = idOf(createNode(challengeBody("Una consulta", ""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(true)));

            verify(motorCatalog, times(1)).findChallenge(any());
            assertThat(nodes.findById(UUID.fromString(nodeId)).orElseThrow().isAvailable()).isTrue();
            assertThat(nodes.findById(UUID.fromString(nodeId)).orElseThrow().isChallengePublished()).isFalse();
        }

        private void motorIsDown() {
            when(motorCatalog.findChallenge(any()))
                    .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor offline")));
        }
    }

    @Nested
    @DisplayName("sin pedir disponibilidad")
    class WithoutTheField {

        @BeforeEach
        void draftChallenge() {
            challengesAre("DRAFT");
        }

        @Test
        @DisplayName("con el desafío en borrador el nodo nace disponible")
        void createNode_should_beAvailable_when_theFieldIsAbsentAndTheChallengeIsADraft() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Sin campo", ""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(true)));

            assertThat(availableInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("un null explícito sobre un borrador también lo deja disponible")
        void createNode_should_beAvailable_when_theFieldIsNullAndTheChallengeIsADraft() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Null", ",\"available\":null"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(true)));

            assertThat(availableInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("con el desafío publicado el nodo nace disponible, como hasta ahora")
        void createNode_should_beAvailable_when_theFieldIsAbsentAndTheChallengeIsPublished() throws Exception {
            lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                    new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED", NodeType.THEORETICAL_CHALLENGE,
                            professor)));

            String nodeId = idOf(createNode(challengeBody("Publicado", ""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(true)));

            assertThat(availableInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("pedirlo disponible explícitamente sobre un borrador se respeta")
        void createNode_should_beAvailable_when_theFieldIsTrueAndTheChallengeIsDraft() throws Exception {
            createNode(challengeBody("Explícito", ",\"available\":true"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(true));
        }
    }

    @Nested
    @DisplayName("pidiéndolo no disponible")
    class Unavailable {

        @Test
        @DisplayName("la respuesta y el roadmap lo muestran no disponible")
        void createNode_should_beUnavailable_when_theFieldIsFalse() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Borrador", UNAVAILABLE))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.available").value(false)));

            assertThat(availableInRoadmap(nodeId)).isFalse();
            assertThat(nodes.findById(UUID.fromString(nodeId)).orElseThrow().isAvailable()).isFalse();
        }

        @Test
        @DisplayName("la respuesta trae la disponibilidad una sola vez")
        void createNode_should_answerAvailableOnce_when_theFieldIsFalse() throws Exception {
            String body = createNode(challengeBody("Una vez", UNAVAILABLE))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();

            assertThat(body.split("\"available\":", -1)).as("una sola clave available").hasSize(2);
        }

        @Test
        @DisplayName("nace no disponible y con su regla inicial en el mismo cuerpo")
        void createNode_should_keepTheInitialRule_when_itIsUnavailable() throws Exception {
            String previous = idOf(createNode(challengeBody("Anterior", "")).andExpect(status().isCreated()));
            String rule = ",\"prerequisite_mode\":\"AND\",\"prerequisite_node_ids\":[\"" + previous + "\"]";

            String nodeId = idOf(createNode(challengeBody("Con regla", rule + UNAVAILABLE))
                    .andExpect(status().isCreated()));

            assertThat(availableInRoadmap(nodeId)).isFalse();
            assertThat(prerequisitesInRoadmap(nodeId)).containsExactly(previous);
        }

        @Test
        @DisplayName("el profesor lo habilita después con su endpoint")
        void updateAvailability_should_enableIt_when_itWasCreatedUnavailable() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Habilitar", UNAVAILABLE)).andExpect(status().isCreated()));

            mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                    .andExpect(status().isOk());

            assertThat(availableInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("editarlo con PUT no lo vuelve disponible")
        void updateNode_should_keepItUnavailable_when_editingOtherFields() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Editar", UNAVAILABLE)).andExpect(status().isCreated()));

            editNode(nodeId, challengeBody("Editado", ""));

            assertThat(availableInRoadmap(nodeId)).isFalse();
        }
    }

    @Nested
    @DisplayName("en la edición")
    class OnUpdate {

        @Test
        @DisplayName("un PUT con available false no apaga un nodo disponible")
        void updateNode_should_ignoreTheField_when_itAsksForUnavailable() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Disponible", ",\"available\":true"))
                    .andExpect(status().isCreated()));

            editNode(nodeId, challengeBody("Sigue disponible", UNAVAILABLE));

            assertThat(availableInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("un PUT con available true no enciende un nodo no disponible")
        void updateNode_should_ignoreTheField_when_itAsksForAvailable() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Apagado", UNAVAILABLE)).andExpect(status().isCreated()));

            editNode(nodeId, challengeBody("Sigue apagado", ",\"available\":true"));

            assertThat(availableInRoadmap(nodeId)).isFalse();
        }

        @Test
        @DisplayName("un PUT que apunta a un desafío en borrador conserva la intención y marca sin publicar")
        void updateNode_should_keepItAvailableButNotPublished_when_theNewChallengeIsDraft() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Disponible", "")).andExpect(status().isCreated()));
            challengesAre("DRAFT");

            editNode(nodeId, challengeBody("Ahora en borrador", ""));

            assertThat(availableInRoadmap(nodeId)).isTrue();
            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }

        @Test
        @DisplayName("un PATCH que apunta a un desafío en borrador también conserva la intención")
        void patchNode_should_keepItAvailableButNotPublished_when_theNewChallengeIsDraft() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Disponible", "")).andExpect(status().isCreated()));
            challengesAre("DRAFT");

            mvc.perform(patch(API + "/nodes/" + nodeId).with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"challenge_id\":\"" + UUID.randomUUID() + "\"}"))
                    .andExpect(status().isOk());

            assertThat(availableInRoadmap(nodeId)).isTrue();
            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }

        @Test
        @DisplayName("un PUT a un desafío publicado vuelve a marcarlo publicado")
        void updateNode_should_markItPublished_when_theNewChallengeIsPublished() throws Exception {
            challengesAre("DRAFT");
            String nodeId = idOf(createNode(challengeBody("Borrador", "")).andExpect(status().isCreated()));
            assertThat(publishedInRoadmap(nodeId)).isFalse();
            challengesAre("PUBLISHED");

            editNode(nodeId, challengeBody("Publicado", ""));

            assertThat(publishedInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("un PUT a un desafío publicado conserva la disponibilidad")
        void updateNode_should_keepItAvailable_when_theNewChallengeIsPublished() throws Exception {
            String nodeId = idOf(createNode(challengeBody("Disponible", "")).andExpect(status().isCreated()));

            editNode(nodeId, challengeBody("Sigue disponible", ""));

            assertThat(availableInRoadmap(nodeId)).isTrue();
        }

        @Test
        @DisplayName("editar un nodo de un desafío en borrador no falla y sigue disponible")
        void updateNode_should_keepTheDraftNodeAvailable_when_editingOtherFields() throws Exception {
            challengesAre("DRAFT");
            String nodeId = idOf(createNode(challengeBody("Borrador estable", "")).andExpect(status().isCreated()));

            editNode(nodeId, challengeBody("Borrador renombrado", ""));

            assertThat(availableInRoadmap(nodeId)).isTrue();
            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }

        @Test
        @DisplayName("un PUT de la recuperación a un borrador ya no se rechaza: no apaga el nodo")
        void updateNode_should_keepTheRecoveryNodeAvailable_when_theNewChallengeIsDraft() throws Exception {
            String nodeId = idOf(createNode(recoveryBody("Recuperación")).andExpect(status().isCreated()));
            challengesAre("DRAFT");

            mvc.perform(put(API + "/nodes/" + nodeId).with(asProfessor())
                            .contentType(MediaType.APPLICATION_JSON).content(recoveryBody("Recuperación")))
                    .andExpect(status().isOk());

            assertThat(availableInRoadmap(nodeId)).isTrue();
            assertThat(publishedInRoadmap(nodeId)).isFalse();
        }
    }

    @Nested
    @DisplayName("con un valor inválido")
    class InvalidValue {

        @Test
        @DisplayName("responde 400 y no crea el nodo")
        void createNode_should_rejectIt_when_theFieldIsNotABoolean() throws Exception {
            long before = nodes.count();

            createNode(challengeBody("Inválido", ",\"available\":\"quizas\"")).andExpect(status().isBadRequest());

            assertThat(nodes.count()).isEqualTo(before);
        }
    }

    private ResultActions createNode(String body) throws Exception {
        return mvc.perform(post(API + "/sections/" + section + "/nodes").with(asProfessor())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void editNode(String nodeId, String body) throws Exception {
        mvc.perform(put(API + "/nodes/" + nodeId).with(asProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private boolean availableInRoadmap(String nodeId) throws Exception {
        List<Boolean> values = JsonPath.read(roadmap(), "$.data.sections[*].nodes[?(@.id == '" + nodeId
                + "')].available");
        assertThat(values).as("el nodo aparece una vez en el roadmap").hasSize(1);
        return values.getFirst();
    }

    private boolean publishedInRoadmap(String nodeId) throws Exception {
        List<Boolean> values = JsonPath.read(roadmap(), "$.data.sections[*].nodes[?(@.id == '" + nodeId
                + "')].challenge_published");
        assertThat(values).as("el nodo aparece una vez en el roadmap").hasSize(1);
        return values.getFirst();
    }

    private List<String> prerequisitesInRoadmap(String nodeId) throws Exception {
        List<List<String>> values = JsonPath.read(roadmap(), "$.data.sections[*].nodes[?(@.id == '" + nodeId
                + "')].prerequisite_node_ids");
        assertThat(values).as("el nodo aparece una vez en el roadmap").hasSize(1);
        return values.getFirst();
    }

    private String roadmap() throws Exception {
        return mvc.perform(get(API + "/courses/" + course).with(asProfessor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String createSection() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(asProfessor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String idOf(ResultActions created) throws Exception {
        return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.data.id");
    }

    /**
     * Cuerpo de un nodo de desafío teórico, con campos extra al final.
     * @param name nombre del nodo
     * @param extraFields campos ya separados por coma, o vacío
     * @return el JSON
     */
    private static String challengeBody(String name, String extraFields) {
        return "{\"type\":\"THEORETICAL_CHALLENGE\",\"name\":\"" + name + "\",\"sort_order\":1,"
                + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":true,"
                + "\"lives_policy\":\"STANDARD\"" + extraFields + "}";
    }

    /**
     * Cuerpo de un nodo de recuperación con su desafío teórico.
     * @param name nombre del nodo
     * @return el JSON
     */
    private static String recoveryBody(String name) {
        return "{\"type\":\"THEORETICAL_CHALLENGE\",\"name\":\"" + name + "\",\"sort_order\":1,"
                + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":false,"
                + "\"lives_policy\":\"RECOVERY\"}";
    }

    /** Headers que inyecta el Gateway para el profesor del curso. */
    private RequestPostProcessor asProfessor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
