package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.accounting.ChestRewardClient;
import com.utn.tpi.roadmap.clients.accounting.InMemoryChestRewardClient;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ChestAttemptState;
import com.utn.tpi.roadmap.repositories.ChestAttemptRepository;
import com.utn.tpi.roadmap.repositories.ChestConfigRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.chest.ChestBoard;
import com.utn.tpi.roadmap.services.chest.ChestDeck;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.utn.tpi.roadmap.support.ChestConfigFixtures.enabledConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Minijuego del cofre por HTTP, con la base real y el doble de Accounting (tpi-accounting#417). */
@SpringBootTest
@ExtendWith(BoundTestOrganization.class)
class ChestGameControllerTest {

    private static final String API = "/api/roadmap";

    private static final String CODE = "$.code";

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private ChestAttemptRepository attempts;

    @Autowired
    private ChestConfigRepository configs;

    @Autowired
    private ChestRewardClient rewardClient;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private InMemoryChestRewardClient rewards;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        attempts.deleteAll();
        configs.deleteAll();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rewards = (InMemoryChestRewardClient) rewardClient;
        rewards.reset();
        when(ownership.isOwner(any(), any())).thenReturn(true);
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(course);
        enrollment.setStudentId(student);
        enrollment.setActive(true);
        studentCourses.save(enrollment);
        configs.save(enabledConfig(course));
    }

    @Nested
    @DisplayName("abrir un intento")
    class Open {

        @Test
        @DisplayName("devuelve las 28 cartas en vista previa, con los ids que usa el front")
        void opensWithThePreview() throws Exception {
            open().andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.attempt_id", notNullValue()))
                    .andExpect(jsonPath("$.data.cards", hasSize(ChestDeck.SIZE)))
                    .andExpect(jsonPath("$.data.cards[0].id").value("kotlin-0"))
                    .andExpect(jsonPath("$.data.cards[1].id").value("kotlin-1"))
                    .andExpect(jsonPath("$.data.cards[1].symbol").value("kotlin"));
        }

        @Test
        @DisplayName("exige estar inscripto")
        void requiresEnrollment() throws Exception {
            mvc.perform(post(attemptsUrl()).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("sin configuración guardada el cofre está apagado y no se puede abrir")
        void anUnconfiguredChestCannotBeOpened() throws Exception {
            configs.deleteAll();

            open().andExpect(status().isConflict())
                    .andExpect(jsonPath(CODE).value("CHEST_DISABLED"));
            assertThat(attempts.count()).isZero();
        }

        @Test
        @DisplayName("un admin sin inscripción tampoco juega, aunque el permiso incluya su rol")
        void rejectsAnAdminWithoutEnrollment() throws Exception {
            mvc.perform(post(attemptsUrl()).with(actingAs(Roles.ADMIN, UUID.randomUUID())))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("no deja jugar a un profesor")
        void rejectsAProfessor() throws Exception {
            mvc.perform(post(attemptsUrl()).with(actingAs(Roles.COURSE_PROFESSOR, student)))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("un intento posterior inmediato es rechazado por cooldown")
        void rejectsImmediateSecondAttemptDueToCooldown() throws Exception {
            openedAttempt();
            mvc.perform(post(attemptsUrl()).with(actingAs(Roles.STUDENT, student)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath(CODE).value("CHEST_COOLDOWN_ACTIVE"));
        }
    }

    @Nested
    @DisplayName("empezar")
    class Start {

        @Test
        @DisplayName("responde la cantidad de cartas sin revelar símbolos ni ids")
        void doesNotRevealTheBoard() throws Exception {
            UUID attempt = openedAttempt();

            String body = start(attempt).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.card_count").value(ChestDeck.SIZE))
                    .andReturn().getResponse().getContentAsString();

            ChestDeck.SYMBOLS.forEach(symbol -> assertThat(body).doesNotContain("\"" + symbol));
            assertThat(body).doesNotContain("cards\"");
        }

        @Test
        @DisplayName("repetirlo no vuelve a barajar")
        void isIdempotent() throws Exception {
            UUID attempt = openedAttempt();
            start(attempt);
            String dealt = stored(attempt).getCards();

            start(attempt).andExpect(status().isOk());

            assertThat(stored(attempt).getCards()).isEqualTo(dealt);
        }

        @Test
        @DisplayName("el intento de otro alumno responde 404")
        void hidesAnotherStudentsAttempt() throws Exception {
            UUID attempt = openedAttempt();

            mvc.perform(post(attemptUrl(attempt) + "/start").with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath(CODE).value("CHEST_ATTEMPT_NOT_FOUND"));
        }
    }

    @Nested
    @DisplayName("elegir cartas")
    class Pick {

        @Test
        @DisplayName("si el profesor apaga el cofre con la partida empezada, elegir responde 409")
        void pickAfterTheProfessorTurnsTheChestOff() throws Exception {
            UUID attempt = startedAttempt();
            mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"enabled\":false,\"reward_coins\":2,\"cooldown_hours\":6}"))
                    .andExpect(status().isOk());

            pick(attempt, 0).andExpect(status().isConflict())
                    .andExpect(jsonPath(CODE).value("CHEST_DISABLED"));
            assertThat(stored(attempt).getState()).isEqualTo(ChestAttemptState.DEALT);
        }

        @Test
        @DisplayName("si el alumno se da de baja con la partida empezada, elegir responde 403")
        void pickAfterTheStudentLeavesTheCohort() throws Exception {
            UUID attempt = startedAttempt();
            StudentCourseEntity enrollment = studentCourses
                    .findByCourseCohortIdAndStudentId(course, student).orElseThrow();
            enrollment.setActive(false);
            studentCourses.save(enrollment);

            pick(attempt, 0).andExpect(status().isForbidden())
                    .andExpect(jsonPath(CODE).value("ROADMAP_STUDENT_NOT_ENROLLED"));
            assertThat(stored(attempt).getState()).isEqualTo(ChestAttemptState.DEALT);
        }

        @Test
        @DisplayName("la primera carta revela solo su símbolo y no da premio")
        void firstCard() throws Exception {
            UUID attempt = startedAttempt();

            pick(attempt, 0).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("FIRST"))
                    .andExpect(jsonPath("$.data.symbol").value(stored(attempt).symbolAt(0)))
                    .andExpect(jsonPath("$.data.reward.status").value("NONE"))
                    .andExpect(jsonPath("$.data.reward.amount", nullValue()));
            assertThat(rewards.calls()).isEmpty();
        }

        @Test
        @DisplayName("repetir la primera carta no resuelve el intento")
        void repeatedFirstCard() throws Exception {
            UUID attempt = startedAttempt();
            pick(attempt, 3);

            pick(attempt, 3).andExpect(jsonPath("$.data.state").value("FIRST"));
        }

        @Test
        @DisplayName("una pareja gana 2 monedas confirmadas por Accounting")
        void winningPair() throws Exception {
            UUID attempt = startedAttempt();
            int second = board(attempt).pairOf(0);
            pick(attempt, 0);

            pick(attempt, second).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("WON"))
                    .andExpect(jsonPath("$.data.symbol").value(stored(attempt).symbolAt(second)))
                    .andExpect(jsonPath("$.data.reward.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.data.reward.amount").value(2.0))
                    .andExpect(jsonPath("$.data.reward.balance_after").value(12.0));
            assertThat(rewards.calls()).singleElement().satisfies(credit -> {
                assertThat(credit.attemptId()).isEqualTo(attempt);
                assertThat(credit.studentId()).isEqualTo(student);
                assertThat(credit.courseCohortId()).isEqualTo(course);
                assertThat(credit.organizationId()).isEqualTo(TestOrganization.ID);
                assertThat(credit.amount()).isEqualByComparingTo("2");
            });
        }

        @Test
        @DisplayName("dos cartas distintas pierden sin llamar a Accounting")
        void losingPair() throws Exception {
            UUID attempt = startedAttempt();
            int second = board(attempt).mismatchOf(0);
            pick(attempt, 0);

            pick(attempt, second).andExpect(jsonPath("$.data.state").value("LOST"))
                    .andExpect(jsonPath("$.data.reward.status").value("NONE"));
            assertThat(rewards.calls()).isEmpty();
        }

        @Test
        @DisplayName("con el intento terminado devuelve el resultado guardado y no acredita de nuevo")
        void finishedAttemptKeepsItsResult() throws Exception {
            UUID attempt = startedAttempt();
            int second = board(attempt).pairOf(0);
            pick(attempt, 0);
            pick(attempt, second);
            int other = board(attempt).mismatchOf(0);

            pick(attempt, other).andExpect(jsonPath("$.data.state").value("WON"))
                    .andExpect(jsonPath("$.data.symbol").value(stored(attempt).symbolAt(second)));
            assertThat(rewards.creditedAttempts()).isEqualTo(1);
            assertThat(rewards.calls()).hasSize(1);
        }

        @Test
        @DisplayName("antes de empezar responde 409")
        void requiresStarting() throws Exception {
            pick(openedAttempt(), 0).andExpect(status().isConflict())
                    .andExpect(jsonPath(CODE).value("CHEST_ATTEMPT_NOT_STARTED"));
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 28})
        @DisplayName("una posición fuera del tablero responde 400")
        void rejectsPositionsOutOfRange(int index) throws Exception {
            pick(startedAttempt(), index).andExpect(status().isBadRequest())
                    .andExpect(jsonPath(CODE).value("CHEST_CARD_OUT_OF_RANGE"));
        }

        @Test
        @DisplayName("acepta la última posición del tablero")
        void acceptsTheLastPosition() throws Exception {
            pick(startedAttempt(), ChestDeck.SIZE - 1).andExpect(status().isOk());
        }

        @Test
        @DisplayName("sin índice responde 400")
        void requiresTheIndex() throws Exception {
            mvc.perform(post(attemptUrl(startedAttempt()) + "/picks").with(actingAs(Roles.STUDENT, student))
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("premio sin confirmar")
    class Settlement {

        @Test
        @DisplayName("si Accounting no responde la victoria queda pendiente, sin saldo")
        void staysPending() throws Exception {
            UUID attempt = startedAttempt();
            int second = board(attempt).pairOf(0);
            pick(attempt, 0);
            rewards.goDown();

            pick(attempt, second).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("WON"))
                    .andExpect(jsonPath("$.data.reward.status").value("PENDING"))
                    .andExpect(jsonPath("$.data.reward.amount").value(2.0))
                    .andExpect(jsonPath("$.data.reward.balance_after", nullValue()));
        }

        @Test
        @DisplayName("un rechazo definitivo queda como fallido y el juego no devuelve error")
        void rejectionIsFinal() throws Exception {
            UUID attempt = startedAttempt();
            int second = board(attempt).pairOf(0);
            pick(attempt, 0);
            rewards.reject("ACCOUNTING_ACCOUNT_INACTIVE");

            pick(attempt, second).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.reward.status").value("FAILED"));
        }

        @Test
        @DisplayName("el estado permite seguir el premio hasta su confirmación")
        void statusFollowsTheReward() throws Exception {
            UUID attempt = startedAttempt();
            int second = board(attempt).pairOf(0);
            pick(attempt, 0);
            rewards.goDown();
            pick(attempt, second);
            attemptStatus(attempt).andExpect(jsonPath("$.data.reward.status").value("PENDING"));
            rewards.recover();

            pick(attempt, second).andExpect(jsonPath("$.data.reward.status").value("CONFIRMED"));

            attemptStatus(attempt).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("WON"))
                    .andExpect(jsonPath("$.data.reward.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.data.reward.balance_after").value(12.0));
            assertThat(rewards.creditedAttempts()).isEqualTo(1);
        }

        @Test
        @DisplayName("el estado de un intento ajeno responde 404")
        void statusIsPrivate() throws Exception {
            UUID attempt = openedAttempt();

            mvc.perform(get(attemptUrl(attempt)).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("configuración del cofre")
    class Configuration {

        @Test
        @DisplayName("sin configuración propone los valores iniciales con el cofre apagado")
        void getsDefaults() throws Exception {
            configs.deleteAll();

            mvc.perform(get(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.enabled").value(false))
                    .andExpect(jsonPath("$.data.reward_coins").value(2))
                    .andExpect(jsonPath("$.data.cooldown_hours").value(6));
        }

        @Test
        @DisplayName("un profesor puede actualizar la configuración")
        void professorCanUpdateConfig() throws Exception {
            String payload = """
                    {
                        "enabled": true,
                        "reward_coins": 5,
                        "cooldown_hours": 12,
                        "expiration_hours": 2
                    }
                    """;
            mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.reward_coins").value(5))
                    .andExpect(jsonPath("$.data.cooldown_hours").value(12))
                    .andExpect(jsonPath("$.data.expiration_hours").value(2));
        }

        @Test
        @DisplayName("un estudiante no puede modificar la configuración")
        void studentCannotUpdateConfig() throws Exception {
            String payload = """
                    {
                        "enabled": false,
                        "reward_coins": 100,
                        "cooldown_hours": 1
                    }
                    """;
            mvc.perform(put(configUrl()).with(actingAs(Roles.STUDENT, student))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("un profesor de otra cohorte no puede consultar la configuración")
        void foreignProfessorCannotGetConfig() throws Exception {
            UUID foreignProfessor = UUID.randomUUID();
            when(ownership.isOwner(foreignProfessor, course)).thenReturn(false);

            mvc.perform(get(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, foreignProfessor)))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("un profesor de otra cohorte no puede modificar la configuración")
        void foreignProfessorCannotUpdateConfig() throws Exception {
            UUID foreignProfessor = UUID.randomUUID();
            when(ownership.isOwner(foreignProfessor, course)).thenReturn(false);

            String payload = """
                    {
                        "enabled": true,
                        "reward_coins": 5,
                        "cooldown_hours": 12
                    }
                    """;
            mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, foreignProfessor))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("rechaza valores inválidos con 400 Bad Request")
        void rejectsInvalidParameters() throws Exception {
            String payload = """
                    {
                        "enabled": true,
                        "reward_coins": 0,
                        "cooldown_hours": -5
                    }
                    """;
            mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest());
        }

        @ParameterizedTest
        @ValueSource(ints = {1, 100000})
        void acceptsRewardBoundaries(int coins) throws Exception {
            String payload = "{\"enabled\":true,\"reward_coins\":" + coins + ",\"cooldown_hours\":6}";
            mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.reward_coins").value(coins));
            assertThat(configs.findByCourseCohortId(course).orElseThrow().getRewardCoins()).isEqualTo(coins);
        }

        @ParameterizedTest
        @ValueSource(ints = {100001, Integer.MAX_VALUE})
        void rejectsExcessiveRewardWithoutChangingConfiguration(int coins) throws Exception {
            int previous = configs.findByCourseCohortId(course).orElseThrow().getRewardCoins();
            String payload = "{\"enabled\":false,\"reward_coins\":" + coins + ",\"cooldown_hours\":6}";
            mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isBadRequest());
            var unchanged = configs.findByCourseCohortId(course).orElseThrow();
            assertThat(unchanged.getRewardCoins()).isEqualTo(previous);
            assertThat(unchanged.isEnabled()).isTrue();
        }

        @Test
        @DisplayName("rechaza jitter_percent mayor a 50 con 400 Bad Request")
        void rejectsJitterAboveMaximum() throws Exception {
            String payload = """
                    {
                        "enabled": true,
                        "reward_coins": 2,
                        "cooldown_hours": 6,
                        "jitter_percent": 51
                    }
                    """;
            mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("estado del cofre para el estudiante")
    class Status {

        @Test
        @DisplayName("sin configuración el alumno ve el cofre apagado y no disponible")
        void anUnconfiguredChestIsOff() throws Exception {
            configs.deleteAll();

            mvc.perform(get(statusUrl()).with(actingAs(Roles.STUDENT, student)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.enabled").value(false))
                    .andExpect(jsonPath("$.data.available").value(false));
        }

        @Test
        @DisplayName("estudiante sin intentos previos puede jugar")
        void canPlayInitially() throws Exception {
            mvc.perform(get(statusUrl()).with(actingAs(Roles.STUDENT, student)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.enabled").value(true))
                    .andExpect(jsonPath("$.data.reward_coins").value(2))
                    .andExpect(jsonPath("$.data.available").value(true))
                    .andExpect(jsonPath("$.data.cooldown_remaining_seconds").value(0));
        }

        @Test
        @DisplayName("después de abrir un cofre queda en cooldown")
        void entersCooldownAfterAttempt() throws Exception {
            openedAttempt();

            mvc.perform(get(statusUrl()).with(actingAs(Roles.STUDENT, student)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.available").value(false))
                    .andExpect(jsonPath("$.data.next_available_at", notNullValue()));
        }

        @Test
        @DisplayName("un admin no lee el estado: es una lectura del propio alumno")
        void rejectsAnAdmin() throws Exception {
            mvc.perform(get(statusUrl()).with(actingAs(Roles.ADMIN, UUID.randomUUID())))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("un profesor tampoco lee el estado del alumno")
        void rejectsAProfessor() throws Exception {
            mvc.perform(get(statusUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("dos aperturas simultáneas del mismo alumno permiten un solo intento")
        void serializesConcurrentOpensInDatabase() throws Exception {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch startGate = new CountDownLatch(1);
            Callable<Integer> call = () -> {
                ready.countDown();
                startGate.await();
                return open().andReturn().getResponse().getStatus();
            };

            try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
                Future<Integer> first = pool.submit(call);
                Future<Integer> second = pool.submit(call);
                ready.await();
                startGate.countDown();
                List<Integer> statuses = List.of(first.get(), second.get());

                assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            }
            assertThat(attempts.countByCourseCohortIdAndStudentId(course, student)).isEqualTo(1L);
        }
    }

    private String configUrl() {
        return API + "/courses/" + course + "/chest-game/config";
    }

    private String statusUrl() {
        return API + "/courses/" + course + "/chest-game/status";
    }

    private String attemptsUrl() {
        return API + "/courses/" + course + "/chest-game/attempts";
    }

    private String attemptUrl(UUID attempt) {
        return attemptsUrl() + "/" + attempt;
    }

    private ResultActions open() throws Exception {
        return mvc.perform(post(attemptsUrl()).with(actingAs(Roles.STUDENT, student)));
    }

    private UUID openedAttempt() throws Exception {
        String body = open().andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(body);
        return UUID.fromString(root.path("data").path("attempt_id").asText());
    }

    private ResultActions start(UUID attempt) throws Exception {
        return mvc.perform(post(attemptUrl(attempt) + "/start").with(actingAs(Roles.STUDENT, student)));
    }

    private UUID startedAttempt() throws Exception {
        UUID attempt = openedAttempt();
        start(attempt);
        return attempt;
    }

    private ResultActions pick(UUID attempt, int index) throws Exception {
        return mvc.perform(post(attemptUrl(attempt) + "/picks").with(actingAs(Roles.STUDENT, student))
                .contentType(MediaType.APPLICATION_JSON).content("{\"index\":" + index + "}"));
    }

    private ResultActions attemptStatus(UUID attempt) throws Exception {
        return mvc.perform(get(attemptUrl(attempt)).with(actingAs(Roles.STUDENT, student)));
    }

    private ChestAttemptEntity stored(UUID attempt) {
        return attempts.findById(attempt).orElseThrow();
    }

    private ChestBoard board(UUID attempt) {
        return new ChestBoard(stored(attempt));
    }

    /** Headers que inyecta el Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
