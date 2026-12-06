package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedParCatalogClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pasos HTTP de los escenarios BDD de nivel del alumno (HU-38, T-38.4). */
public class StudentLevelBddSteps {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas con su XP acumulado. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Curva PAR-09 controlable, sin red. */
    @Autowired
    private FixedParCatalogClient pars;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Curso aislado del escenario. */
    private UUID courseId;

    /** Alumno aislado del escenario. */
    private UUID studentId;

    /** Respuesta del HUD. */
    private ResultActions response;

    /** Prepara un curso y un alumno nuevos por escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        response = null;
    }

    /**
     * Fija la curva PAR-09 de tres niveles.
     * @param second XP del nivel 2
     * @param third XP del nivel 3
     */
    @Dado("la curva de niveles con el nivel 2 en {int} XP y el nivel 3 en {int} XP")
    public void levelCurve(int second, int third) {
        pars.setCurve(List.of(new ParLevel(1, 0), new ParLevel(2, second), new ParLevel(3, third)));
    }

    /**
     * Matricula al alumno con XP acumulado.
     * @param xp XP total del alumno en el curso
     */
    @Dado("un alumno inscripto con {int} XP")
    public void enrolledStudentWithXp(int xp) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setTotalXp(xp);
        studentCourses.save(state);
    }

    /**
     * El HUD pide el nivel del alumno autenticado.
     * @throws Exception si falla el request
     */
    @Cuando("abre su HUD")
    public void opensHud() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId + "/students/me/level")
                .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", studentId.toString())
                .header("X-User-Roles", Roles.STUDENT));
    }

    /**
     * Verifica el nivel mostrado.
     * @param level nivel esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("ve el nivel {int}")
    public void seesLevel(int level) throws Exception {
        response.andExpect(status().isOk()).andExpect(jsonPath("$.data.level").value(level));
    }

    /**
     * Verifica el XP que falta para el siguiente nivel.
     * @param xp XP faltante esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("le faltan {int} XP para el siguiente nivel")
    public void missingXp(int xp) throws Exception {
        response.andExpect(jsonPath("$.data.xp_to_next_level").value(xp))
                .andExpect(jsonPath("$.data.max_level").value(false));
    }

    /**
     * Verifica que el alumno está en el nivel máximo.
     * @throws Exception si falla la verificación
     */
    @Entonces("ve nivel máximo")
    public void seesMaxLevel() throws Exception {
        response.andExpect(jsonPath("$.data.max_level").value(true))
                .andExpect(jsonPath("$.data.xp_to_next_level").doesNotExist());
    }
}
