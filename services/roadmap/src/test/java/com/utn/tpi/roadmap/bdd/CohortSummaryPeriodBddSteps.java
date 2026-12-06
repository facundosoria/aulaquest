package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pasos HTTP del resumen de cohorte por período (#355). */
public class CohortSummaryPeriodBddSteps {
    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";
    /** Hora local en la que se registran los movimientos del escenario. */
    private static final int NOON = 12;

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;
    /** Roadmap principal de la cohorte. */
    @Autowired
    private RoadmapRepository roadmaps;
    /** Matrículas con su XP acumulada. */
    @Autowired
    private StudentCourseRepository studentCourses;
    /** Ledger de XP. */
    @Autowired
    private XpMovementRepository movements;
    /** Acceso directo para fechar los movimientos: recorded_at lo pone Hibernate al guardar. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;
    /** Cohorte aislada del escenario. */
    private UUID courseId;
    /** Alumnos de la cohorte. */
    private List<UUID> students;
    /** Respuesta del resumen. */
    private ResultActions response;

    /** Prepara una cohorte nueva por escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        students = new ArrayList<>();
        response = null;
    }

    /** Crea la cohorte con su roadmap principal y alumnos con XP acumulada.
     * @param count cantidad de alumnos
     * @param xp XP acumulada de cada uno
     */
    @Dado("la cohorte del resumen con {int} alumnos que acumulan {int} XP cada uno")
    public void cohortWithStudents(int count, int xp) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setName("Principal");
        roadmap.setPrimary(true);
        roadmaps.saveAndFlush(roadmap);
        for (int index = 0; index < count; index++) {
            StudentCourseEntity enrollment = new StudentCourseEntity();
            enrollment.setCourseCohortId(courseId);
            enrollment.setStudentId(UUID.randomUUID());
            enrollment.setActive(true);
            enrollment.setTotalXp(xp);
            students.add(studentCourses.saveAndFlush(enrollment).getStudentId());
        }
    }

    /** Registra un cierre con XP para cada alumno en la fecha dada.
     * @param xp XP de cada movimiento
     * @param date fecha ISO del movimiento
     */
    @Dado("cada alumno del resumen ganó {int} XP el {string}")
    public void everyStudentEarned(int xp, String date) {
        students.forEach(student -> record(XpMovementEntity.builder()
                .eventId(UUID.randomUUID()).courseCohortId(courseId).studentId(student)
                .challengeId(UUID.randomUUID()).xp(xp).countedInCourse(true).build(), date));
    }

    /** Registra una rectificación negativa del primer alumno.
     * @param xp XP que pierde
     * @param date fecha ISO de la rectificación
     */
    @Dado("el primer alumno del resumen perdió {int} XP por una rectificación el {string}")
    public void firstStudentLost(int xp, String date) {
        record(XpMovementEntity.builder()
                .eventId(UUID.randomUUID()).courseCohortId(courseId).studentId(students.getFirst())
                .challengeId(UUID.randomUUID()).attemptId(UUID.randomUUID()).resultRevision(2)
                .status("APPROVED").xp(-xp).countedInCourse(true).build(), date);
    }

    /** Pide el resumen sin período.
     * @throws Exception si falla el request
     */
    @Cuando("el administrador pide el resumen de la cohorte")
    public void adminAsksAccumulated() throws Exception {
        response = mvc.perform(asAdmin(get(API + "/courses/" + courseId + "/progress/summary")));
    }

    /** Pide el resumen de un período.
     * @param from fecha ISO inicial
     * @param to fecha ISO final
     * @throws Exception si falla el request
     */
    @Cuando("el administrador pide el resumen de la cohorte del {string} al {string}")
    public void adminAsksPeriod(String from, String to) throws Exception {
        response = mvc.perform(asAdmin(get(API + "/courses/" + courseId + "/progress/summary")
                .param("from", from).param("to", to)));
    }

    /** Verifica la XP total.
     * @param total XP esperada
     * @throws Exception si falla la verificación
     */
    @Entonces("el resumen informa {int} XP en total")
    public void reportsTotal(int total) throws Exception {
        response.andExpect(status().isOk()).andExpect(jsonPath("$.data.xp.total").value(total));
    }

    /** Verifica el promedio de XP. Se recibe entero porque {double} en una feature en
     * español toma el punto como separador de miles.
     * @param average promedio esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("el promedio de XP del resumen es {int}")
    public void reportsAverage(int average) throws Exception {
        response.andExpect(jsonPath("$.data.xp.average").value((double) average));
    }

    /** Verifica que el resumen es el acumulado.
     * @throws Exception si falla la verificación
     */
    @Entonces("el resumen no informa período")
    public void reportsNoPeriod() throws Exception {
        response.andExpect(jsonPath("$.data.period").isEmpty());
    }

    /** Verifica el período informado.
     * @param from fecha ISO inicial
     * @param to fecha ISO final
     * @throws Exception si falla la verificación
     */
    @Entonces("el resumen informa el período del {string} al {string}")
    public void reportsPeriod(String from, String to) throws Exception {
        response.andExpect(jsonPath("$.data.period.from").value(from))
                .andExpect(jsonPath("$.data.period.to").value(to));
    }

    /** Verifica el rechazo del rango.
     * @throws Exception si falla la verificación
     */
    @Entonces("el resumen se rechaza por rango inválido")
    public void rejectsRange() throws Exception {
        response.andExpect(status().isBadRequest());
    }

    /** Guarda el movimiento y le fija la fecha al mediodía argentino.
     * @param movement movimiento a guardar
     * @param date fecha ISO
     */
    private void record(XpMovementEntity movement, String date) {
        XpMovementEntity saved = movements.saveAndFlush(movement);
        Instant at = LocalDate.parse(date).atTime(NOON, 0).atZone(StudentZone.ID).toInstant();
        jdbc.update("UPDATE xp_movement SET recorded_at = ? WHERE id = ?", Timestamp.from(at), saved.getId());
    }

    /** Agrega los headers del Gateway de un administrador.
     * @param request request base
     * @return request autenticado
     */
    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return request.header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", UUID.randomUUID().toString())
                .header("X-User-Roles", Roles.ADMIN);
    }
}
