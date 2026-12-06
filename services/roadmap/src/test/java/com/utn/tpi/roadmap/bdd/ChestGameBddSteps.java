package com.utn.tpi.roadmap.bdd;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.accounting.ChestRewardClient;
import com.utn.tpi.roadmap.clients.accounting.InMemoryChestRewardClient;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.ChestAttemptRepository;
import com.utn.tpi.roadmap.repositories.ChestConfigRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.chest.ChestBoard;
import com.utn.tpi.roadmap.services.chest.ChestDeck;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.TestOrganization;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestConfigFixtures.enabledConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pasos HTTP de los escenarios BDD del minijuego del cofre (tpi-accounting#417). */
public class ChestGameBddSteps {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Estado del premio en la respuesta. */
    private static final String REWARD_STATUS = "$.data.reward.status";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Intentos guardados, para conocer el reparto. */
    @Autowired
    private ChestAttemptRepository attempts;

    /** Configuración del cofre por cohorte. */
    @Autowired
    private ChestConfigRepository configs;

    /** Pertenencia por cohorte (doble mutable de BddSpringConfiguration). */
    @Autowired
    private CohortOwnershipClient ownership;

    /** Doble de Accounting. */
    @Autowired
    private ChestRewardClient rewardClient;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Curso aislado del escenario. */
    private UUID courseId;

    /** Alumno aislado del escenario. */
    private UUID studentId;

    /** Intento del escenario. */
    private UUID attemptId;

    /** Posición de la última elección. */
    private int lastIndex;

    /** Última respuesta. */
    private ResultActions response;

    /** Prepara un curso y un alumno nuevos por escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        attemptId = null;
        response = null;
        ((FixedOwnershipClient) ownership).setOwner(true);
        rewards().reset();
    }

    /** El profesor prende el cofre de la cohorte: sin eso el cofre está apagado. */
    @Dado("que el profesor prendió el cofre del curso")
    public void professorTurnedTheChestOn() {
        OrganizationContext.withOrganization(TestOrganization.ID, () -> configs.save(enabledConfig(courseId)));
    }

    /**
     * Un alumno inscripto en otra cohorte, donde el profesor nunca prendió el cofre,
     * intenta abrirlo.
     * @throws Exception si falla el pedido
     */
    @Cuando("un alumno inscripto en un curso sin el cofre prendido intenta abrirlo")
    public void studentOpensAnUnconfiguredChest() throws Exception {
        UUID otherCourse = UUID.randomUUID();
        enroll(otherCourse, studentId);
        response = mvc.perform(post(API + "/courses/" + otherCourse + "/chest-game/attempts")
                .with(actingAs(studentId)));
    }

    /**
     * El profesor apaga el cofre con la partida del alumno abierta.
     * @throws Exception si falla el pedido
     */
    @Cuando("el profesor apaga el cofre")
    public void professorTurnsTheChestOff() throws Exception {
        mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"reward_coins\":2,\"cooldown_hours\":6}"))
                .andExpect(status().isOk());
    }

    /** El alumno se da de baja de la cohorte con la partida abierta. */
    @Cuando("el alumno se da de baja del curso")
    public void studentLeavesTheCohort() {
        OrganizationContext.withOrganization(TestOrganization.ID, () -> {
            StudentCourseEntity enrollment = studentCourses
                    .findByCourseCohortIdAndStudentId(courseId, studentId).orElseThrow();
            enrollment.setActive(false);
            studentCourses.save(enrollment);
        });
    }

    /**
     * Elige una carta de la partida en curso.
     * @param index posición
     * @throws Exception si falla el pedido
     */
    @Cuando("elige la carta {int}")
    public void picksACard(int index) throws Exception {
        pick(index);
    }

    /**
     * Inscribe al alumno y abre un intento.
     * @throws Exception si falla el pedido
     */
    @Dado("un alumno inscripto que abre el cofre")
    public void anEnrolledStudentOpensTheChest() throws Exception {
        enroll(courseId, studentId);
        String body = mvc.perform(post(attemptsUrl()).with(actingAs(studentId)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        attemptId = UUID.fromString(new ObjectMapper().readTree(body).path("data").path("attempt_id").asText());
    }

    /**
     * El profesor dueño de la cohorte configura las monedas del cofre por HTTP.
     * @param coins cantidad de monedas
     * @throws Exception si falla el pedido
     */
    @Dado("que el profesor configura el cofre con {int} monedas")
    public void professorConfiguresReward(int coins) throws Exception {
        ((FixedOwnershipClient) ownership).setOwner(true);
        mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"reward_coins\":" + coins + ",\"cooldown_hours\":6}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reward_coins").value(coins));
    }

    /**
     * Un profesor ajeno a la cohorte intenta modificar la configuración del cofre por HTTP.
     * @param coins cantidad de monedas
     * @throws Exception si falla el pedido
     */
    @Cuando("un profesor ajeno intenta configurar el cofre con {int} monedas")
    public void foreignProfessorTriesToConfigureReward(int coins) throws Exception {
        ((FixedOwnershipClient) ownership).setOwner(false);
        response = mvc.perform(put(configUrl()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"reward_coins\":" + coins + ",\"cooldown_hours\":6}"));
    }

    /**
     * Abre otro intento inmediatamente con el mismo alumno.
     * @throws Exception si falla el pedido
     */
    @Cuando("otro intento se abre inmediatamente por el mismo alumno")
    public void studentOpensSecondAttemptImmediately() throws Exception {
        response = mvc.perform(post(attemptsUrl()).with(actingAs(studentId)));
    }

    /** Hace que el doble de Accounting falle. */
    @Dado("que Accounting no responde")
    public void accountingIsDown() {
        rewards().goDown();
    }

    /**
     * Hace que el doble de Accounting rechace el crédito.
     * @param code código del rechazo
     */
    @Dado("que Accounting rechaza el crédito con {string}")
    public void accountingRejects(String code) {
        rewards().reject(code);
    }

    /**
     * Empieza la partida.
     * @throws Exception si falla el pedido
     */
    @Cuando("empieza la partida")
    public void starts() throws Exception {
        response = mvc.perform(post(attemptUrl() + "/start").with(actingAs(studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card_count").value(ChestDeck.SIZE));
    }

    /**
     * Elige dos cartas iguales.
     * @throws Exception si falla el pedido
     */
    @Cuando("elige dos cartas que forman pareja")
    public void picksAPair() throws Exception {
        pick(0);
        pick(new ChestBoard(stored()).pairOf(0));
    }

    /**
     * Elige dos cartas distintas.
     * @throws Exception si falla el pedido
     */
    @Cuando("elige dos cartas que no forman pareja")
    public void picksAMismatch() throws Exception {
        pick(0);
        pick(new ChestBoard(stored()).mismatchOf(0));
    }

    /**
     * Repite la última elección.
     * @throws Exception si falla el pedido
     */
    @Cuando("reintenta la última elección")
    public void retriesTheLastPick() throws Exception {
        pick(lastIndex);
    }

    /**
     * Levanta Accounting y repite la última elección.
     * @throws Exception si falla el pedido
     */
    @Cuando("Accounting vuelve a responder y se reintenta la última elección")
    public void accountingRecoversAndTheLastPickIsRetried() throws Exception {
        rewards().recover();
        pick(lastIndex);
    }

    /**
     * Elige sin haber empezado.
     * @param index posición
     * @throws Exception si falla el pedido
     */
    @Cuando("elige la carta {int} sin empezar la partida")
    public void picksBeforeStarting(int index) throws Exception {
        pick(index);
    }

    /**
     * Otro alumno usa el intento.
     * @throws Exception si falla el pedido
     */
    @Cuando("otro alumno intenta empezar la partida")
    public void anotherStudentStarts() throws Exception {
        response = mvc.perform(post(attemptUrl() + "/start").with(actingAs(UUID.randomUUID())));
    }

    /**
     * Verifica la victoria.
     * @throws Exception si falla la lectura
     */
    @Entonces("gana la partida")
    public void wins() throws Exception {
        response.andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("WON"));
    }

    /**
     * Verifica la derrota.
     * @throws Exception si falla la lectura
     */
    @Entonces("pierde la partida")
    public void loses() throws Exception {
        response.andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("LOST"));
    }

    /**
     * Verifica el premio confirmado.
     * @param coins monedas esperadas
     * @throws Exception si falla la lectura
     */
    @Entonces("el premio queda confirmado por {int} monedas")
    public void rewardConfirmed(int coins) throws Exception {
        response.andExpect(jsonPath(REWARD_STATUS).value("CONFIRMED"))
                .andExpect(jsonPath("$.data.reward.amount").value((double) coins));
    }

    /**
     * Verifica el premio pendiente.
     * @throws Exception si falla la lectura
     */
    @Entonces("el premio queda pendiente")
    public void rewardPending() throws Exception {
        response.andExpect(jsonPath(REWARD_STATUS).value("PENDING"));
    }

    /**
     * Verifica el premio fallido.
     * @throws Exception si falla la lectura
     */
    @Entonces("el premio queda fallido")
    public void rewardFailed() throws Exception {
        response.andExpect(jsonPath(REWARD_STATUS).value("FAILED"));
    }

    /**
     * Verifica que no hay premio.
     * @throws Exception si falla la lectura
     */
    @Entonces("el intento no tiene premio")
    public void noReward() throws Exception {
        response.andExpect(jsonPath(REWARD_STATUS).value("NONE"));
    }

    /** Verifica un único crédito. */
    @Entonces("Accounting acreditó el intento una sola vez")
    public void creditedOnce() {
        assertThat(rewards().creditedAttempts()).isEqualTo(1);
    }

    /** Verifica que no hubo créditos. */
    @Entonces("Accounting no recibió ningún crédito")
    public void notCredited() {
        assertThat(rewards().calls()).isEmpty();
    }

    /**
     * Verifica que la respuesta no revela el reparto.
     * @throws Exception si falla la lectura
     */
    @Entonces("la respuesta no incluye ningún símbolo")
    public void revealsNoSymbol() throws Exception {
        String body = response.andReturn().getResponse().getContentAsString();
        ChestDeck.SYMBOLS.forEach(symbol -> assertThat(body).doesNotContain("\"" + symbol));
    }

    /**
     * Verifica un error de la partida.
     * @param httpStatus estado esperado
     * @param code código esperado
     * @throws Exception si falla la lectura
     */
    @Entonces("la partida responde {int} con el código {string}")
    public void respondsWith(int httpStatus, String code) throws Exception {
        response.andExpect(status().is(httpStatus)).andExpect(jsonPath("$.code").value(code));
    }

    private void enroll(UUID course, UUID student) {
        OrganizationContext.withOrganization(TestOrganization.ID, () -> {
            StudentCourseEntity enrollment = new StudentCourseEntity();
            enrollment.setCourseCohortId(course);
            enrollment.setStudentId(student);
            enrollment.setActive(true);
            studentCourses.save(enrollment);
        });
    }

    private void pick(int index) throws Exception {
        lastIndex = index;
        response = mvc.perform(post(attemptUrl() + "/picks").with(actingAs(studentId))
                .contentType(MediaType.APPLICATION_JSON).content("{\"index\":" + index + "}"));
    }

    private ChestAttemptEntity stored() {
        return OrganizationContext.withOrganization(TestOrganization.ID,
                () -> attempts.findById(attemptId).orElseThrow());
    }

    private InMemoryChestRewardClient rewards() {
        return (InMemoryChestRewardClient) rewardClient;
    }

    private String configUrl() {
        return API + "/courses/" + courseId + "/chest-game/config";
    }

    private String attemptsUrl() {
        return API + "/courses/" + courseId + "/chest-game/attempts";
    }

    private String attemptUrl() {
        return attemptsUrl() + "/" + attemptId;
    }

    /** Headers que inyecta el Gateway para el alumno. */
    private static RequestPostProcessor actingAs(UUID userId) {
        return actingAs(Roles.STUDENT, userId);
    }

    /** Headers que inyecta el Gateway con el rol pedido. */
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
